package com.iafenvoy.causality.runtime.engine;

import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.compat.sect.SectGeography;
import com.iafenvoy.causality.config.CausalitySettings;
import com.iafenvoy.causality.data.simulation.RegionProvider;
import com.iafenvoy.causality.data.simulation.Simulation;
import com.iafenvoy.causality.data.world.Geography;
import com.iafenvoy.causality.data.world.SectSite;
import com.iafenvoy.causality.runtime.SpatialSchedule;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Each immutable sample is due at the next logical tick. Uncommitted inputs survive a save.
 */
public final class Frames implements AutoCloseable {
    private ExecutorService pool;
    private Ledger owner;
    private final Deque<Ledger.Origin> waiting = new ArrayDeque<>();
    private final List<CompletableFuture<List<Cell>>> queries = new ArrayList<>();
    private final Map<String, Cell> mapped = new TreeMap<>();
    private final Map<String, CompletableFuture<List<SectSite>>> surveys = new TreeMap<>();
    private static final int QUERY_LIMIT = 8;
    private List<CompletableFuture<List<Cell>>> pending = List.of();

    private static List<Cell> cells(List<Ledger.Origin> inputs, Simulation sim) {
        List<Cell> result = new ArrayList<>();
        for (Ledger.Origin o : inputs) {
            String dimension = o.dimension();
            result.add(new Cell("dimension", o.owner("dimension", sim), new Ledger.Origin(null, "", dimension, 0, 0)));
            RegionProvider.Region region = sim.provider().locate(dimension, o.x(), o.z(), sim.regionChunks(), null);
            if (region != null) result.add(new Cell("region", region.key(),
                    new Ledger.Origin(null, "", dimension, region.anchorX(), region.anchorZ())));
            result.add(new Cell("local", o.owner("local", sim), new Ledger.Origin(null, "", dimension, o.x(), o.z())));
        }
        return result;
    }

    void sample(Ledger ledger, Program plan) {
        Simulation sim = plan.simulation();
        if (!sampling(ledger) || !due(plan, ledger.time())) return;
        ArrayList<Ledger.Origin> sampled = new ArrayList<>();
        int radius = sim.radius();
        for (ServerPlayer player : ServerRuntime.server().getPlayerList().getPlayers()) {
            if (sim.sect() && !SectGeography.supports(player.level())) continue;
            Ledger.Origin center = Ledger.Origin.of(player);
            if (radius == 0) {
                sampled.add(center);
                continue;
            }
            for (int x = center.x() - radius; x <= center.x() + radius; x++)
                for (int z = center.z() - radius; z <= center.z() + radius; z++)
                    if (player.level().getChunkSource().getChunkNow(x, z) != null)
                        sampled.add(sim.sect() && x == center.x() && z == center.z() ? center : new Ledger.Origin(null, "", center.dimension(), x, z));
        }
        if (!sampled.isEmpty()) this.submit(ledger, plan, List.copyOf(sampled));
    }

    public void submit(Ledger ledger, Program plan, List<Ledger.Origin> inputs) {
        if (plan.simulation().sect()) {
            inputs = inputs.stream().map(o -> new Ledger.Origin(null, "", o.dimension(), o.x(), o.z(), null, o.blockX(), o.blockZ()))
                    .distinct().sorted(Comparator.comparing(Ledger.Origin::dimension).thenComparingInt(Ledger.Origin::blockX).thenComparingInt(Ledger.Origin::blockZ))
                    .toList();
        }
        ledger.freeze(inputs);
        this.start(ledger, plan, ledger.frozen());
    }

    private void start(Ledger ledger, Program plan, List<Ledger.Origin> inputs) {
        this.discard();
        this.owner = ledger;
        Simulation sim = plan.simulation();
        if (sim.sect()) {
            this.waiting.addAll(inputs);
            return;
        }
        CausalitySettings.Workers w = CausalitySettings.COMMON.workers;
        int cap = Math.min(w.maxUncommittedTasks.getValue(), Math.min(w.runtimeParallelismCap.getValue(), w.maxPrefetchTasks.getValue()));
        if (cap < 2 || inputs.size() < 128) {
            this.pending = List.of(CompletableFuture.completedFuture(cells(inputs, sim)));
            return;
        }
        if (this.pool == null)
            this.pool = Executors.newFixedThreadPool(cap, Thread.ofPlatform().name("causality-regions-", 0).factory());
        int batch = Math.ceilDiv(inputs.size(), cap);
        List<CompletableFuture<List<Cell>>> jobs = new ArrayList<>();
        for (int i = 0; i < inputs.size(); i += batch) {
            List<Ledger.Origin> slice = inputs.subList(i, Math.min(i + batch, inputs.size()));
            jobs.add(CompletableFuture.supplyAsync(() -> cells(slice, sim), this.pool));
        }
        this.pending = List.copyOf(jobs);
    }

    public boolean commit(Ledger ledger, Program plan) {
        if (this.owner == null && !ledger.hasFrame()) return true;
        if (this.owner != ledger) {
            this.discard();
            if (ledger.hasFrame()) this.start(ledger, plan, ledger.frozen());
        }
        if (!ledger.hasFrame()) return true;
        if (plan.simulation().sect()) return this.commitAtlas(ledger, plan);
        if (this.pending.stream().anyMatch(job -> !job.isDone())) return false;
        Map<String, Cell> unique = new TreeMap<>();
        try {
            for (CompletableFuture<List<Cell>> job : this.pending)
                for (Cell cell : job.join())
                    unique.put(cell.key, cell);
        } catch (CompletionException ex) {
            Causality.LOGGER.error("Recomputing failed spatial batch on server thread", ex);
            unique.clear();
            for (Cell cell : cells(ledger.frozen(), plan.simulation()))
                unique.put(cell.key, cell);
        }
        ledger.submitCells(List.copyOf(unique.values()), plan);
        this.discard();
        return true;
    }

    private boolean commitAtlas(Ledger ledger, Program plan) {
        MinecraftServer server = ServerRuntime.server();
        Simulation sim = plan.simulation();
        // Consume in sorted request order even if a later lookup completed first.
        while (!this.queries.isEmpty() && this.queries.getFirst().isDone())
            for (Cell cell : this.queries.removeFirst().getNow(List.of()))
                this.mapped.putIfAbsent(cell.kind() + "/" + cell.key(), cell);
        while (!this.waiting.isEmpty() && this.queries.size() < QUERY_LIMIT) {
            Ledger.Origin input = this.waiting.removeFirst();
            ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(input.dimension())));
            if (level == null || !SectGeography.supports(level)) continue;
            CompletableFuture<Optional<Geography>> lookup = SectGeography.at(level, input.blockX(), input.blockZ(), sim.language());
            this.queries.add(lookup.thenApply(result -> {
                List<Cell> cells = new ArrayList<>();
                if (result.isEmpty()) return cells;
                Ledger.Origin located = input.located(result.get());
                for (String kind : List.of("dimension", "continent", "domain", "region", "local")) {
                    String key = located.owner(kind, sim);
                    if (key != null)
                        cells.add(new Cell(kind, key, located));
                }
                return cells;
            }).exceptionally(ex -> {
                Causality.LOGGER.warn("Sect geography query failed at {} (sample skipped)", input, ex);
                return List.of();
            }));
        }
        if (!this.queries.isEmpty()) return false;
        if (sim.sectType() != null) {
            for (Cell cell : this.mapped.values())
                if (cell.kind().equals("continent") && ledger.time() % sim.interval("continent") == 0) {
                    Ledger.Origin o = cell.origin();
                    if (!ledger.needsSurvey(cell.key())) continue;
                    this.surveys.computeIfAbsent(cell.key(), _ -> {
                        ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(o.dimension())));
                        return SectGeography.surveyActive(level, o, sim.language());
                    });
                }
            if (this.surveys.values().stream().anyMatch(job -> !job.isDone())) return false;
            this.surveys.forEach((key, job) -> {
                if (job.isCompletedExceptionally()) {
                    Causality.LOGGER.warn("Sect directory unavailable: {}", key);
                    return;
                }
                ledger.discover(plan, key);
                ledger.survey(plan, job.getNow(List.of()));
                ledger.surveyed(key);
            });
        }
        for (Cell cell : this.mapped.values())
            if (cell.kind().equals("continent")) {
                ledger.remember(cell.key(), cell.origin());
                ledger.discover(plan, cell.key());
            }
        ledger.submitCells(this.mapped.values().stream().filter(cell -> !cell.kind().equals("continent") || OfflineContinents.period(plan) == 0).toList(), plan);
        this.discard();
        return true;
    }

    private void discard() {
        for (CompletableFuture<List<Cell>> job : this.queries) job.cancel(false);
        this.surveys.clear();
        this.waiting.clear();
        this.queries.clear();
        this.mapped.clear();
        for (CompletableFuture<List<Cell>> job : this.pending) job.cancel(false);
        this.pending = List.of();
        this.owner = null;
    }

    static boolean enabled(Program plan, String kind) {
        return kind.equals("continent") && (plan.simulation().sectType() != null || plan.simulation().sect() && plan.simulation().regionalHistory().isPresent()) || plan.subscriptions().containsKey("causality:" + kind + "_active");
    }

    static boolean due(Program plan, long tick) {
        for (String kind : Simulation.SPATIAL)
            if (enabled(plan, kind) && tick % plan.simulation().interval(kind) == 0) return true;
        return false;
    }

    static boolean sampling(Ledger ledger) {
        return SpatialSchedule.sample(!ServerRuntime.server().getPlayerList().getPlayers().isEmpty(), ledger.skipping());
    }

    static boolean sampled(Program plan) {
        Map<String, List<Program.Rule>> index = plan.subscriptions();
        //FIXME::
        return enabled(plan, "continent")
                || index.containsKey("causality:domain_active")
                || index.containsKey("causality:dimension_active")
                || index.containsKey("causality:region_active")
                || index.containsKey("causality:local_active");
    }

    @Override
    public void close() {
        this.discard();
        if (this.pool != null) {
            this.pool.close();
            this.pool = null;
        }
    }

    record Cell(String kind, String key, Ledger.Origin origin) {
    }
}
