package com.iafenvoy.causality.runtime.engine;

import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.api.CausalityEvents.*;
import com.iafenvoy.causality.api.HistoryPage;
import com.iafenvoy.causality.api.HistoryPage.*;
import com.iafenvoy.causality.api.SectResidences;
import com.iafenvoy.causality.api.SkipSettlement;
import com.iafenvoy.causality.compat.sect.SectGeography;
import com.iafenvoy.causality.config.CausalitySettings;
import com.iafenvoy.causality.data.calendar.CalendarInterval;
import com.iafenvoy.causality.data.calendar.WorldCalendar;
import com.iafenvoy.causality.data.event.EventInstance;
import com.iafenvoy.causality.data.history.Almanac;
import com.iafenvoy.causality.data.history.BookIndex;
import com.iafenvoy.causality.data.history.HistoricalName;
import com.iafenvoy.causality.data.simulation.RegionProvider;
import com.iafenvoy.causality.data.simulation.Simulation;
import com.iafenvoy.causality.data.world.*;
import com.iafenvoy.causality.runtime.SpatialSchedule;
import com.iafenvoy.causality.runtime.engine.LedgerSnapshot.Point;
import com.iafenvoy.causality.runtime.engine.LedgerSnapshot.Reform;
import com.iafenvoy.causality.runtime.engine.LedgerSnapshot.Scheduled;
import com.iafenvoy.causality.runtime.engine.LedgerSnapshot.Site;
import com.iafenvoy.causality.runtime.history.Archive;
import com.iafenvoy.causality.runtime.history.Journal;
import com.iafenvoy.causality.runtime.history.JournalEntry;
import com.iafenvoy.causality.runtime.history.JournalRecord;
import com.iafenvoy.causality.runtime.storage.FactStore;
import com.iafenvoy.causality.runtime.storage.PlayerStore;
import com.iafenvoy.causality.runtime.storage.TimelineProgress;
import com.iafenvoy.saturn.data.cost.CostPayment;
import com.iafenvoy.saturn.data.cost.context.CostContext;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Decoder;
import com.mojang.serialization.DynamicOps;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.SavedDataStorage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public final class Ledger extends SavedData {
    // SavedDataStorage accepts partial results. Never install a ledger with missing events or jobs.
    public static final Codec<Ledger> CODEC = Codec.of(LedgerSnapshot.CODEC.comap(Ledger::state), new Decoder<>() {
        @Override
        public <T> DataResult<Pair<Ledger, T>> decode(DynamicOps<T> ops, T input) {
            DataResult<Pair<LedgerSnapshot, T>> decoded = LedgerSnapshot.CODEC.decode(ops, input);
            if (decoded.error().isPresent()) return DataResult.error(decoded.error().get()::message);
            return decoded.map(pair -> pair.mapFirst(Ledger::new));
        }
    });
    private static final SavedDataType<Ledger> TYPE = new SavedDataType<>(Causality.id("ledger"), Ledger::new, CODEC, null);
    private SettlementLog settlements = new SettlementLog(false);
    private Scheduler scheduler = new Scheduler();
    private OfflineContinents continents = new OfflineContinents(Map.of());
    private Compatibility.Binding binding;
    private WorldCalendar baseCalendar;
    private TimelineProgress progress;
    private FactStore facts;
    private PlayerStore players;
    private Archive archive;
    private WorldCalendar calendar;
    private ObjectStore store = new ObjectStore();
    private Object historySource = new Object();
    private long clock, seed;
    private final Map<String, Site> sites = new HashMap<>();
    private final Map<String, Long> surveys = new HashMap<>();
    private List<Point> frame;
    private Journal journal;
    private boolean executing;
    private final Map<String, Integer> dispatched = new HashMap<>();
    private int lastDrained;
    private final SettlementOrder participants = new SettlementOrder();
    private Identifier blocked;
    private boolean inBatch;
    private int retryDelay, historyWork;

    public static WorldCalendar storedCalendar(CompoundTag tag) {
        WorldCalendar base = tag.read("calendar", WorldCalendar.BASE_CODEC).orElse(WorldCalendar.DEFAULT);
        return storedCalendar(base, tag.read("eraChanges", LedgerSnapshot.REFORMS).orElse(List.of()));
    }

    private static WorldCalendar storedCalendar(WorldCalendar base, List<Reform> changes) {
        return changes.isEmpty() ? base : base.withChanges(changes.stream().map(c -> c.resolve(base)).toList());
    }

    public static Ledger get() {
        MinecraftServer server = ServerRuntime.server();
        SavedDataStorage storage = server.getDataStorage();
        Ledger loaded = storage.get(TYPE);
        if (loaded != null) return loaded;
        // A failed read also returns null. Only create a ledger when its file is genuinely absent.
        Path path = TYPE.id().withSuffix(".dat").resolveAgainst(server.getWorldPath(LevelResource.DATA));
        if (!Files.notExists(path))
            throw new IllegalStateException("Cannot read causality ledger; refusing to overwrite " + path);
        return storage.computeIfAbsent(TYPE);
    }

    private static long boundary(long now, long end, long period) {
        long delta = period - Math.floorMod(now, period);
        return delta < end - now ? now + delta : end;
    }

    private static int worldPeriod(Program p) {
        return p.subscriptions().containsKey("causality:world_tick") ? p.simulation().interval("world") : 0;
    }

    public Ledger() {
        this.journal = new Journal();
        this.progress = new TimelineProgress();
        this.players = new PlayerStore();
        this.facts = new FactStore();
        this.calendar = WorldCalendar.DEFAULT;
    }

    public Ledger(CompoundTag snapshot) {
        this(LedgerSnapshot.CODEC.parse(NbtOps.INSTANCE, snapshot).getOrThrow());
    }

    private Ledger(LedgerSnapshot state) {
        this.restore(state, storedCalendar(state.calendar().orElse(WorldCalendar.DEFAULT), state.reforms()));
    }

    void remember(String key, Origin origin) {
        if (this.continents.remember(key, origin)) this.setDirty();
    }

    public WorldCalendar calendar() {
        return this.calendar;
    }

    private void commitEra(Turn t) {
        this.calendar = t.calendar;
    }

    boolean hasFrame() {
        return this.frame != null;
    }

    void freeze(List<Origin> inputs) {
        if (this.hasFrame()) throw new IllegalStateException("Outstanding frame");
        this.frame = inputs.stream().map(Point::of).toList();
        this.setDirty();
    }

    List<Origin> frozen() {
        return this.frame.stream().map(Point::origin).toList();
    }

    void submitCells(List<Frames.Cell> cells, Program plan) {
        for (Frames.Cell cell : cells) {
            String signal = "causality:" + cell.kind() + "_active";
            if (!plan.simulation().tiers().isEmpty() && this.time() % plan.simulation().interval(cell.kind()) != 0)
                continue;
            if (cell.kind().equals("continent")) this.discover(plan, cell.key());
            if (plan.subscriptions().containsKey(signal))
                this.replace(new Turn.Timer("~area/" + (plan.simulation().sect() ? cell.kind() + "/" : "") + cell.key(), this.time() + 1, 0, signal), cell.origin());
        }
        this.frame = null;
        this.setDirty();
    }

    private void restore(LedgerSnapshot state, WorldCalendar calendar) {
        this.store = state.objects();
        this.historySource = new Object();
        this.settlements = state.settlements().orElseGet(() -> new SettlementLog(!this.store.editions.isEmpty()));
        this.binding = state.binding().orElse(null);
        this.baseCalendar = state.calendar().orElse(null);
        this.progress = state.progress();
        this.players = state.players();
        this.facts = state.facts();
        this.clock = state.clock();
        this.seed = state.seed();
        this.frame = state.frame().orElse(null);
        this.calendar = calendar;
        this.journal = state.journal();
        this.archive = null;
        this.scheduler = state.scheduler();
        this.continents = state.continents();
        this.sites.clear();
        this.sites.putAll(state.sites());
        this.surveys.clear();
        this.surveys.putAll(state.surveys());
    }

    private LedgerSnapshot state() {
        return new LedgerSnapshot(this.clock, this.seed, this.scheduler, this.continents, Optional.ofNullable(this.frame), this.calendar.changes().stream().map(Reform::of).toList(), this.sites, this.surveys, this.store, this.journal, this.facts, this.players, this.progress, Optional.ofNullable(this.binding), Optional.ofNullable(this.baseCalendar), Optional.of(this.settlements));
    }

    public CompoundTag exportCopy() {
        return (CompoundTag) LedgerSnapshot.CODEC.encodeStart(NbtOps.INSTANCE, this.state()).getOrThrow();
    }

    public CompoundTag snapshot() {
        return (CompoundTag) CODEC.encodeStart(NbtOps.INSTANCE, this).getOrThrow();
    }

    public String profile(String fallback) {
        return this.binding == null ? fallback : this.binding.profile();
    }

    public void bind(String id, Program plan) {
        this.binding = Compatibility.bind(this.binding, id, plan, this.scheduler.jobs.values());
        this.setDirty();
    }

    public void validateVersion(String version) {
        if (this.binding == null || !version.equals(this.binding.version()))
            throw new IllegalStateException("Restore original datapack: " + this.profile(""));
    }

    public String credit(Program plan, UUID id, String profileName) {
        if (!plan.identity().enabled()) return profileName;
        String name = this.players.get(id).name();
        return name.isEmpty() ? plan.identity().fallback().resolve(id, profileName) : name;
    }

    public void rename(UUID id, String name) {
        if (this.players.rename(id, name)) this.setDirty();
    }

    public int withdrawRefund(ServerPlayer player) {
        if (this.executing) return 0;
        this.executing = true;
        try {
            int paid = this.players.withdraw(player);
            if (paid > 0) this.setDirty();
            return paid;
        } finally {
            this.executing = false;
        }
    }

    public long count(UUID id) {
        return this.players.get(id).count();
    }

    boolean started() {
        return this.progress.started();
    }

    void begin() {
        if (!this.started()) {
            this.progress.begin();
            this.setDirty();
        }
    }

    public long time() {
        return this.clock;
    }

    public long serial() {
        return this.journal.size();
    }

    public void bootstrapWorld(Program plan) {
        List<SectSite> sites = !this.initialized() && plan.simulation().sectType() != null ? SectGeography.initial(plan.simulation())
                : List.of();
        this.bootstrap(plan, ServerRuntime.server().overworld().getSeed(), sites);
    }

    long siteRevision(Program plan) {
        return this.store.versions.getOrDefault(plan.simulation().sectType(), 0L);
    }

    boolean initialized() {
        return this.progress.initialized();
    }

    public Optional<RegionalHistory> regionalHistory(String key) {
        return Optional.ofNullable(this.store.regions.get(key));
    }

    public void discover(Program plan, String key) {
        if (!this.initialized() || this.store.regions.containsKey(key)) return;
        plan.simulation().regionalHistory().ifPresent(policy -> {
            this.store.regions.put(key, RegionalHistory.compile(policy, this.calendar, key, this.seed,
                    -plan.historyTicks(), this.time(), this.store.milestones));
            this.setDirty();
        });
    }

    public void survey(Program plan, List<SectSite> entries) {
        if (entries.isEmpty()) return;
        Objects.requireNonNull(plan.simulation().sectType());
        for (SectSite site : entries.stream().sorted(Comparator.comparing(SectSite::key)).toList()) {
            if (site.origin().geography() != null) {
                String key = site.origin().owner("continent", plan.simulation());
                if (key != null) this.remember(key, site.origin());
                if (key != null && plan.simulation().regionalHistory().isPresent()) {
                    if (this.initialized()) this.discover(plan, key);
                    else this.store.regions.putIfAbsent(key, new RegionalHistory(this.time(), List.of()));
                }
            }
            Site row = this.sites.get(site.key());
            if (row == null) {
                long before = this.serial();
                this.transact(plan, site.origin(), "causality:sect_register", null, this.time(), 0, false, null, site);
                if (this.serial() == before) continue; // full population: retry at a later survey
            } else if (row.generated() && !site.generated()) continue;
            Site next = Site.of(row == null ? this.serial() : row.first(), site);
            if (row != null && !row.location().equals(next.location())) {
                this.store.history.correct(new Calibration(this.geographyRevision() + 1, site.key(), this.time(), row.location(), next.location()));
                Address holder = this.store.history.latest.get(site.key());
                if (holder != null && holder.arrived() && !row.place().equals(next.place())) {
                    ObjectStore.Row updated = this.store.rows.get(holder.sect()).copy();
                    updated.place = next.place();
                    updated.region = updated.place.domain().isEmpty() ? updated.place.continentName() : updated.place.domainName();
                    this.store.rows.put(holder.sect(), updated);
                }
            }
            this.sites.put(site.key(), next);
            this.setDirty();
        }
    }

    boolean needsSurvey(String key) {
        return this.time() - this.surveys.getOrDefault(key, -24000L) >= 24000;
    }

    void surveyed(String key) {
        this.surveys.put(key, this.time());
        this.setDirty();
    }

    /**
     * Latest holder per physical site; an extinct predecessor alone does not imply a ruin.
     */
    public List<SectSite.Holding> holdings(Program plan) {
        List<SectSite.Holding> result = new ArrayList<>();
        this.store.history.latest.forEach((key, d) -> result.add(new SectSite.Holding(
                this.sites.get(key).resolve(key), this.object(plan, d.sect()).orElseThrow(), !d.arrived())));
        return List.copyOf(result);
    }

    public Optional<Fact> historicalFact(long eventId) {
        return Optional.ofNullable(this.settlements.facts.get(eventId));
    }

    public HistoryPage<Life> objectChanges(long after, int limit) {
        return HistoryIndex.page(this.store.history.lives, Life::tick, Long.MIN_VALUE, Long.MAX_VALUE, after, limit);
    }

    /**
     * In-memory identity of the currently loaded history streams.
     */
    public Object historySource() {
        return this.historySource;
    }

    public HistoryPage<Address> residenceChanges(long from, long through, long after, int limit) {
        return HistoryIndex.page(this.store.history.addresses, Address::tick, from, through, after, limit);
    }

    public long geographyRevision() {
        return this.store.history.corrections.size();
    }

    public HistoryPage<Calibration> geographyChanges(long after, int limit) {
        return HistoryIndex.page(this.store.history.corrections, Calibration::tick, Long.MIN_VALUE, Long.MAX_VALUE, after, limit);
    }

    public List<Stay> residenceHistory(String sect) {
        return this.store.history.stays(sect);
    }

    public Response relocate(Program plan, String sect, String destination, long sourceVersion, long targetVersion) {
        if (!this.initialized() || this.executing || this.fenced() || (this.skipping() && !this.inBatch) || this.session().settledThrough() < this.time())
            return new Response(Status.BUSY, "settling");
        ObjectStore.Row row = this.store.rows.get(sect);
        Address target = this.store.history.latest.get(destination);
        if (row == null || row.death != null || row.site.isEmpty() || target == null || !row.type.equals(plan.simulation().sectType()))
            return new Response(Status.REJECTED, "unknown site or inactive sect");
        Address source = this.store.history.latest.get(row.site);
        if (source.eventId() != sourceVersion || target.eventId() != targetVersion || !source.arrived() || !source.sect().equals(sect) || target.arrived())
            return new Response(Status.STALE, "occupancy");
        SectSite site = this.sites.get(destination).resolve(destination);
        this.transact(plan, site.origin(), "causality:sect_move", null, this.time(), 0, false, sect, site);
        return new Response(Status.ACCEPTED, Optional.of(new Receipt(this.serial(), this.time())), "");
    }

    public Optional<SectResidences> residences(long tick) {
        if (!this.initialized()) return Optional.empty();
        Session state = this.session();
        if (!state.ready() || tick > state.settledThrough()) return Optional.empty();
        Map<String, SectResidences.Residence> result = new HashMap<>();
        Map<String, String> bySect = new HashMap<>();
        for (Address d : this.store.history.addresses) {
            if (d.tick() > tick) continue;
            if (d.arrived()) bySect.put(d.sect(), d.site());
            Location site = this.store.history.at(d.site(), tick, this.sites.get(d.site()));
            result.put(d.site(), new SectResidences.Residence(d.site(), site.dimension(), site.blockX(), site.blockZ(), site.geography(), d.arrived() ? Optional.of(d.sect()) : Optional.empty(), d.tick(), d.eventId()));
        }
        return Optional.of(new SectResidences(result, bySect));
    }

    public List<SectSite.Occupancy> sects(Program plan) {
        if (plan.simulation().sectType() == null) return List.of();

        ArrayList<SectSite.Occupancy> result = new ArrayList<>();
        for (WorldObject obj : this.objects(plan, true))
            if (obj.type().equals(plan.simulation().sectType())) {
                ObjectStore.Row row = this.store.rows.get(obj.id());
                String key = row.site;
                SectSite site = key.isEmpty() ? null : this.sites.get(key).resolve(key);
                result.add(new SectSite.Occupancy(obj, site, row.place));
            }
        return List.copyOf(result);
    }

    public int pending() {
        return this.scheduler.queue.size();
    }

    public Optional<WorldObject> object(Program plan, String id) {
        ObjectStore.Row r = this.store.rows.get(id);
        if (r == null) return Optional.empty();
        ObjectCatalog.Type definition = plan.catalog().type(r.type);
        TreeMap<String, Integer> stats = new TreeMap<>();
        for (String key : definition.facts().keySet())
            stats.put(key, ObjectTurn.value(r, definition, key, this.time()));
        return Optional.of(new WorldObject(id, r.type, r.name, r.region, r.parent, r.born, r.death, r.origin, r.version, Collections.unmodifiableMap(stats), Collections.unmodifiableMap(new TreeMap<>(r.relations)), Optional.ofNullable(r.generated).map(HistoricalName::frozen)));
    }

    public List<EventInstance> instances() {
        return this.store.editions.values().stream().sorted(Comparator.comparingLong(EventInstance::source).thenComparingLong(EventInstance::edition)).toList();
    }

    public List<EventInstance> instances(Identifier series) {
        return this.store.instances(series);
    }

    public Optional<EventInstance> instance(Identifier series, String scope, long edition) {
        String lane = EventInstance.lane(series, scope);
        return Optional.ofNullable(edition == 0 ? this.store.lanes.get(lane) : this.store.editions.get(lane + "/" + edition));
    }

    public List<Relation> relations(String id, long tick) {
        return this.store.relations(id, tick);
    }

    public List<Relation> relationHistory(String id) {
        return this.store.relationHistory(id);
    }

    public List<WorldObject> objects(Program p, boolean includeRetired) {
        return (includeRetired ? this.store.rows.keySet() : this.store.live.keySet()).stream().sorted(Comparator.comparingLong(Long::parseLong)).map(id -> this.object(p, id).orElseThrow()).toList();
    }

    public List<Long> objectHistory(String objectId, long beforeExclusive, int limit) {
        if (beforeExclusive <= 1) return List.of();
        if (limit < 1 || limit > 512) throw new IllegalArgumentException("Expected 1..512 events");
        ArrayList<Long> result = new ArrayList<>();
        for (long i = Math.min(this.serial(), beforeExclusive - 1);
             i > 0 && result.size() < limit;
             i--) {
            if (this.journal.read(i) instanceof JournalEntry row && row.objects().isPresent() && Arrays.asList(row.objects().get().split(",")).contains(objectId))
                result.add(i);
        }
        return List.copyOf(result);
    }

    public Set<Long> causes(long id) {
        if (id < 1 || id > this.serial() || !(this.journal.read(id) instanceof JournalEntry row)) return Set.of();
        TreeSet<Long> result = new TreeSet<>(row.reads().values());
        if (row.parent() > 0) result.add(row.parent());
        return Collections.unmodifiableSet(result);
    }

    public String trace(long id) {
        if (id < 1 || id > this.serial()) return "Unknown event #" + id;
        return JournalRecord.CODEC.encodeStart(NbtOps.INSTANCE, this.journal.read(id)).getOrThrow().toString();
    }

    public void ready(Program p, UUID id, String fallback) {
        this.fire(p, new Origin(id, fallback, "minecraft:overworld", 0, 0), "causality:player_ready", null);
    }

    public void bootstrap(Program p, long seed) {
        if (p.simulation().sectType() != null && !this.initialized())
            throw new IllegalArgumentException("Sect history requires bootstrapWorld or a site snapshot");
        this.bootstrap(p, seed, List.of());
    }

    public void bootstrap(Program p, long seed, List<SectSite> sites) {
        if (this.initialized()) return;
        Ledger stage = new Ledger(this.exportCopy());
        stage.seed = seed;
        if (p.explicitCalendar()) stage.baseCalendar = p.calendar();
        stage.calendar = p.calendar();
        if (p.history() != null) {
            CausalitySettings.Workers w = CausalitySettings.COMMON.workers;
            List<Almanac.Page> pages = p.history().generate(seed, w.bootstrapParallelismCap.getValue(), w.maxUncommittedTasks.getValue());

            try {
                if (p.historyTicks() > 0) {
                    Almanac.simulationProgress = 0;
                    stage.clock = -p.historyTicks();
                    stage.survey(p, sites);
                    stage.fire(p, Origin.WORLD, "causality:history_start", null);
                }
                for (Almanac.Page page : pages) {
                    stage.advanceHistory(p, -page.before());
                    long root = stage.serial() + 1;
                    stage.journal.append(root, new JournalRecord.Chapter(page.id(), page.choice().text(),
                            -page.before(), page.choice().views()));
                    if (page.choice().signal() != null)
                        stage.transact(p, Origin.WORLD, page.choice().signal(), null, -page.before(), root, false);
                }
                stage.advanceHistory(p, 0);
            } finally {
                Almanac.simulationProgress = -1;
            }
        }
        stage.fire(p, Origin.WORLD, "causality:world_ready", null);
        if (p.historyTicks() > 0 && stage.serial() > CausalitySettings.COMMON.scheduler.historyLimit.getValue())
            throw new IllegalStateException("History record limit exceeded");
        stage.progress.markInitialized();
        this.restore(stage.state(), stage.calendar);
        this.setDirty();
    }

    public List<String> read(BookIndex index, Almanac catalog) {
        return this.read(index, catalog, null);
    }

    public List<String> read(BookIndex index, Almanac catalog, String language) {
        if (!index.valid() || !catalog.authors().containsKey(index.author().toString()))
            return List.of();
        if (this.archive == null) {
            this.archive = new Archive();
            for (long id : this.journal.publications())
                this.archive.append(id, this.journal.read(id), catalog.primary());
        }
        return this.archive.read(index, this.time(), this.baseCalendar != null ? this.calendar : null, language);
    }

    // External notifications cannot be rejected like interactive choices. Keep them in arrival
    // order
    // behind all already due timers, even if the save happens halfway through a frame.
    void receive(Program p, ServerPlayer player, String signal) {
        if (!p.subscriptions().containsKey(signal)) return;
        Origin origin = Origin.of(player);
        if (!this.progress.fenced() && !this.executing) {
            this.fire(p, origin, signal, player);
            return;
        }
        long seq = this.progress.nextInput();
        String key = "~input/" + String.format(Locale.ROOT, "%019d", seq);
        long due = this.time() + (this.executing && this.progress.fenced() ? 2 : 1);
        this.replace(new Turn.Timer(key, due, this.executing ? this.serial() : 0, signal), origin);
        this.setDirty();
    }

    public String fire(Program p, Origin o, String signal, ServerPlayer player) {
        if (player != null && !player.getUUID().equals(o.actor))
            throw new IllegalArgumentException("Actor mismatch");
        if (this.progress.fenced()) throw new IllegalStateException("Finishing scheduled work");
        return this.transact(p, o, signal, player, this.time(), 0, false);
    }

    public Session session() {
        boolean ready = this.initialized() && !this.executing && !this.fenced();
        long water = this.scheduler.queue.isEmpty() ? this.time() : Math.min(this.time(), this.scheduler.queue.first().due() - 1);
        return new Session(Identifier.parse(this.profile("")), ready, this.time(), 0, this.skipping(), this.initialized() ? water : -1);
    }

    public Page committed(long after, int limit, Set<Identifier> filter) {
        return this.settlements.page(this, after, limit, filter);
    }

    public OptionalLong effectiveTick(Identifier series, String scope, long edition, String stage) {
        OptionalLong value = this.settlements.effectiveTick(series, scope, edition, stage);
        return value.isPresent() && value.getAsLong() <= this.time() ? value : OptionalLong.empty();
    }

    public Response submit(Program plan, Request request, ServerPlayer player) {
        if (!request.profileId().toString().equals(this.profile("")))
            return new Response(Status.STALE, "profile");
        if (request.requestId().isBlank() || request.requestId().length() > 256 || request.actorId().isBlank()
                || request.actorId().length() > 256 || request.scope().length() > 512 || request.expectedStage().length() > 128)
            return new Response(Status.REJECTED, "invalid fields");
        String signal = request.signalId().toString();
        Map<String, String> schema = plan.inputs().get(request.signalId());
        if (schema == null && plan.choices().contains(signal)) schema = Map.of();
        if (schema == null || !schema.keySet().equals(request.facts().keySet()))
            return new Response(Status.REJECTED, "undeclared signal or fields");
        StringBuilder payload = new StringBuilder();
        for (Object field : List.of(request.series(), request.scope(), signal, request.actorId(),
                request.expectedEdition(), request.expectedStage())) {
            payload.append(field.toString().length()).append(':').append(field);
        }
        for (Map.Entry<String, Object> e : new TreeMap<>(request.facts()).entrySet()) {
            Object value = e.getValue();
            boolean valid = switch (schema.get(e.getKey())) {
                case "string" -> value instanceof String s && s.length() <= 512;
                case "boolean" -> value instanceof Boolean;
                case "long" -> value instanceof Long;
                case "int" -> value instanceof Integer;
                default -> false;
            };
            if (!valid) return new Response(Status.REJECTED, "invalid " + e.getKey());
            payload.append(e.getKey()).append(':').append(value.toString().length()).append(':').append(value);
        }
        if (payload.length() > 8192) return new Response(Status.REJECTED, "payload too large");
        SettlementLog.Stamp previous = this.settlements.requests.get(request.requestId());
        if (previous != null) return previous.payload().contentEquals(payload) ? previous.response(Status.DUPLICATE)
                : new Response(Status.REJECTED, "request id conflict");
        if (!this.initialized() || this.executing || this.fenced() || (this.skipping() && !this.inBatch) || this.session().settledThrough() < this.time())
            return new Response(Status.BUSY, "settling");
        if (request.facts().get("occurred") instanceof Long occurred && occurred > this.time())
            return new Response(Status.REJECTED, "future occurrence");
        Optional<EventInstance> current = this.instance(request.series(), request.scope(), 0);
        if (current.map(EventInstance::edition).orElse(0L) != request.expectedEdition()
                || !current.map(EventInstance::stage).orElse("absent").equals(request.expectedStage()))
            return new Response(Status.STALE, "edition or stage");
        if (player != null && !request.actorId().equals("player:" + player.getUUID()))
            return new Response(Status.REJECTED, "actor mismatch");
        Origin origin = player == null ? Origin.WORLD : Origin.of(player);
        if (player == null && request.actorId().startsWith("player:")) {
            try {
                UUID uuid = UUID.fromString(request.actorId().substring(7));
                if (!request.actorId().equals("player:" + uuid)) throw new IllegalArgumentException();
                origin = new Origin(uuid, uuid.toString(), "minecraft:overworld", 0, 0);
            } catch (IllegalArgumentException ex) {
                return new Response(Status.REJECTED, "invalid player");
            }
        }
        long before = this.serial();
        try {
            this.transact(plan, origin, signal, player, this.time(), 0, false, null, null, request, payload.toString());
        } catch (IllegalStateException | IllegalArgumentException ex) {
            if (this.serial() != before) throw ex;
            return new Response(Status.REJECTED, String.valueOf(ex.getMessage()));
        }
        SettlementLog.Stamp stamp = this.settlements.requests.get(request.requestId());
        return stamp == null ? new Response(Status.REJECTED, "no matching rule") : stamp.response(Status.ACCEPTED);
    }

    public String explain(Program p, Origin o, String signal, ServerPlayer player) {
        return this.transact(p, o, signal, player, this.time(), 0, true);
    }

    private String transact(Program p, Origin o, String signal, ServerPlayer actor, long tick, long parent, boolean dry) {
        return this.transact(p, o, signal, actor, tick, parent, dry, null);
    }

    private String transact(Program p, Origin o, String signal, ServerPlayer actor, long tick, long parent, boolean dry, String objectId) {
        return this.transact(p, o, signal, actor, tick, parent, dry, objectId, null);
    }

    private String transact(Program p, Origin o, String signal, ServerPlayer actor, long tick, long parent, boolean dry, String objectId, SectSite site) {
        return this.transact(p, o, signal, actor, tick, parent, dry, objectId, site, null, null);
    }

    private String transact(Program p, Origin o, String signal, ServerPlayer actor, long tick, long parent, boolean dry, String objectId, SectSite site, Request request, String payload) {
        if (this.executing) throw new IllegalStateException("Reentrant signal");
        this.executing = true;
        try {
            Turn t = new Turn(p, o, this.seed, tick, this.serial(), this.facts::read, actor);
            t.request = request;
            t.calendar = this.calendar;
            t.objects.bind(this.store);
            if (objectId != null && objectId.startsWith("~instance/")) t.world.due(objectId);
            else t.objects.addressed = objectId;
            if (site == null) t.run(signal, parent);
            else if (objectId != null) t.relocate(objectId, site);
            else t.register(site);
            t.world.validateDeadline();
            if (dry || t.records.isEmpty()) return t.explanations.toString();
            EventInstance target = null;
            if (request != null) {
                for (EventInstance row : t.world.changes.values()) {
                    if (!row.series().equals(request.series())) continue;
                    long expected = request.expectedEdition();
                    boolean reopened = row.edition() == expected + 1 && row.source() > this.serial();
                    if (!row.scope().equals(request.scope()) || (row.edition() != expected && !reopened))
                        throw new IllegalArgumentException("wrong target");
                    target = row;
                }
                if (target == null) throw new IllegalArgumentException("no instance change");
            }
            if (!t.payments.isEmpty()) {
                if (!t.costs.isEmpty()) throw new IllegalStateException("Cannot mix Saturn cost with escrow");
                this.players.settle(t.payments, o.actor, actor);
            }
            if (!t.costs.isEmpty()) {
                CostPayment payment = CostPayment.of(CostContext.of(actor, t.formulaForPayment(), signal));
                if (payment.price(t.costs).isPresent() || payment.settleExact().getFailure().isPresent())
                    throw new IllegalStateException("Payment refused: " + signal);
            }
            t.objects.commit();
            if (t.reform != null) this.commitEra(t);
            t.writes.forEach(this.facts::write);
            for (Turn.Entry entry : t.records) {
                HashMap<String, Long> dependencies = new HashMap<>();
                entry.reads().forEach((key, id) -> {
                    if (id < entry.id()) dependencies.put(key, id);
                });
                Optional<UUID> participant = Optional.ofNullable(o.actor);
                Optional<String> credit = participant.map(id -> this.credit(p, id, o.name));
                Map<String, String> lines = t.publications.get(entry.id());
                Optional<Map<String, String>> views = Optional.empty();
                if (lines != null) {
                    WorldCalendar.Era era = this.calendar.at(tick, entry.id()).era();
                    String eraName = era == null ? "初始" : era.name();
                    Map<String, String> rendered = new LinkedHashMap<>();
                    lines.forEach((author, line) -> rendered.put(author, line.replace("{era}", eraName)
                            .replace("{name}", credit.orElse(""))));
                    views = Optional.of(rendered);
                }
                Map<String, Map<String, String>> variants = t.variants.getOrDefault(entry.id(), Map.of());
                variants.forEach((language, texts) -> texts.replaceAll((key, text) -> key.equals("title") ? text : text
                        .replace("{era}", this.calendar.eraLabel(tick, entry.id(), language)).replace("{name}", credit.orElse(""))));
                JournalEntry record = new JournalEntry(entry.rule(), entry.parent(), entry.signal(), entry.owner(), tick, entry.detail(),
                        dependencies, Optional.ofNullable(t.participants.get(entry.id())),
                        Optional.ofNullable(t.titles.get(entry.id())), Optional.ofNullable(t.levels.get(entry.id())),
                        Optional.ofNullable(o.geography), participant, participant.map(id -> this.players.get(id).revision()),
                        credit, views, variants);
                this.journal.append(entry.id(), record);
                if (views.isPresent() && this.archive != null)
                    this.archive.append(entry.id(), record, p.history().primary());
                if (entry.owner().equals("world") && p.simulation().regionalHistory().isPresent()) {
                    Identifier signalId = Identifier.tryParse(entry.signal());
                    if (signalId != null && p.simulation().regionalHistory().get().tracks(signalId))
                        this.store.milestones.add(new RegionalHistory.Milestone(tick, entry.id(), signalId));
                }
            }
            this.settlements.append(t.world.changes.values(), tick, request != null ? request.actorId() : o.actor == null ? "" : "player:" + o.actor);
            if (request != null)
                this.settlements.record(request.requestId(), new SettlementLog.Stamp(payload, target.updated(), tick, Optional.of(request.facts())));
            if (o.actor != null) this.players.recordEvents(o.actor, t.records.size());
            for (Turn.Timer timer : t.timers.values()) this.scheduler.replace(tick, timer, o);
            this.setDirty();
            for (Runnable action : t.actions)
                try {
                    action.run();
                } catch (RuntimeException ex) {
                    Causality.LOGGER.error("Post-commit action failed: {}", signal, ex);
                }
            return t.explanations.toString();
        } finally {
            this.executing = false;
        }
    }

    private void replace(Turn.Timer timer, Origin o) {
        this.scheduler.replace(this.time(), timer, o);
    }

    public int failures() {
        return this.scheduler.failures.size();
    }

    public String failedJobs(long after) {
        StringJoiner lines = new StringJoiner("\n");
        this.scheduler.failures.tailMap(after, false).values().stream().limit(20).forEach(f -> lines.add("#" + f.id() + " " + f.key() + " " + f.original().signal() + " tick=" + f.tick() + " retries=" + f.retries() + (f.stale() ? " superseded" : "")));
        return lines.length() == 0 ? "No failed jobs" : lines.toString();
    }

    public String inspectFailure(long id) {
        return Objects.toString(this.scheduler.failures.get(id), "Unknown failure #" + id);
    }

    public boolean resolveFailure(Program plan, long id, boolean retry) {
        Scheduler.Failure f = this.scheduler.failures.get(id);
        if (f == null || this.executing || this.fenced() || this.skipping()) return false;
        Scheduled timer = f.original();
        if (retry && (f.stale() || this.scheduler.jobs.containsKey(f.key()) || !plan.subscriptions().containsKey(timer.signal())))
            return false;
        this.scheduler.removeFailure(f);
        this.setDirty();
        this.scheduler.log(this.time(), f.key(), retry ? "retry" : "discard", 0, timer.parent(), timer);
        if (!retry) return true;
        try {
            this.dispatch(plan, f.key(), timer, this.time(), Phase.LIVE);
            return true;
        } catch (RuntimeException ex) {
            this.scheduler.fail(this.time(), f.key(), timer, ex, f);
            return false;
        }
    }

    private void dispatch(Program p, String key, Scheduled timer, long tick, Phase phase) {
        Origin origin = timer.origin();
        UUID id = origin.actor();
        String objectId = key.startsWith("object:") ? key.substring(7, key.indexOf('|')) : null;
        if (objectId != null && !this.store.live.containsKey(objectId)) {
            this.scheduler.log(tick, key, "retired", 0, timer.parent(), timer);
            return;
        }
        long before = this.serial();
        this.transact(p, origin, timer.signal(), id == null || phase == Phase.HISTORY ? null : ServerRuntime.server().getPlayerList().getPlayer(id), tick, timer.parent(), false, key.startsWith("~instance/") ? key : objectId);
        boolean matched = this.serial() > before;
        this.scheduler.log(tick, key, matched ? "execute" : "unmatched", matched ? before + 1 : 0, timer.parent(), timer);
    }

    private boolean drain(Program p, Phase phase, long until, int limit, long deadline) {
        this.lastDrained = 0;
        while (!this.scheduler.queue.isEmpty() && this.scheduler.queue.first().due() <= until) {
            if (phase == Phase.HISTORY && this.lastDrained >= 16384)
                throw new IllegalStateException("History timer limit exceeded");
            if (this.lastDrained >= limit || (this.lastDrained > 0 && System.nanoTime() >= deadline))
                return false;
            Scheduler.Job job = this.scheduler.queue.first();
            Scheduled timer = this.scheduler.jobs.get(job.key());
            if (phase == Phase.LIVE && job.key().startsWith("~area/")) {
                String kind = timer.signal().substring("causality:".length(), timer.signal().length() - "_active".length());
                if (this.dispatched.merge(kind, 1, Integer::sum) > p.simulation().quota(kind)) return false;
            }
            this.scheduler.pop(job);
            this.setDirty();
            this.lastDrained++;
            try {
                this.dispatch(p, job.key(), timer, job.due(), phase);
            } catch (RuntimeException ex) {
                if (phase == Phase.HISTORY) throw ex;
                this.scheduler.fail(job.due(), job.key(), timer, ex, null);
                Causality.LOGGER.error("Quarantined timer {}", job, ex);
            }
        }
        return true;
    }

    public long target() {
        return this.progress.target(this.time());
    }

    boolean fenced() {
        return this.progress.fenced();
    }

    long skipStart() {
        return this.progress.skipStart(this.time());
    }

    public boolean skipping() {
        return this.progress.skipping();
    }

    public void registerParticipant(Identifier id, SkipSettlement.Participant participant) {
        this.registerParticipant(id, Set.of(), participant);
    }

    public void registerParticipant(Identifier id, Set<Identifier> after, SkipSettlement.Participant participant) {
        if (this.inBatch) throw new IllegalStateException("Reentrant registration");
        this.participants.register(id, after, participant);
        if (this.skipping() && this.progress.participants().putIfAbsent(id, this.skipStart()) == null) this.setDirty();
        if (id.equals(this.blocked)) {
            this.blocked = null;
            this.retryDelay = 0;
        }
    }

    public Optional<Identifier> pendingSettlement() {
        return this.skipping() ? this.participants.pending(this.progress.participants(), this.target()) : Optional.empty();
    }

    public SkipSettlement.State settlement() {
        long water = this.session().settledThrough();
        for (long value : this.progress.participants().values()) water = Math.min(water, value);
        return new SkipSettlement.State(this.target(), water, this.progress.participants(), Optional.ofNullable(this.blocked));
    }

    private void settleBatch() {
        if (this.retryDelay > 0) {
            this.retryDelay--;
            return;
        }
        Identifier id = this.pendingSettlement().orElse(null);
        if (id != null) {
            this.inBatch = true;
            try {
                SkipSettlement.Participant handler = this.participants.get(id);
                if (handler == null) throw new IllegalStateException("Participant not registered");
                long water = this.progress.participants().get(id);
                long next = handler.advance(this.skipStart(), water, this.target());
                if (next < water || next > this.target())
                    throw new IllegalStateException("Invalid settlement watermark " + next);
                this.progress.participants().put(id, next);
                this.blocked = null;
                this.setDirty();
            } catch (RuntimeException ex) {
                if (!id.equals(this.blocked)) Causality.LOGGER.error("Skip blocked by {}", id, ex);
                this.blocked = id;
                this.retryDelay = 19;
                return;
            } finally {
                this.inBatch = false;
            }

        }
        if (this.progress.participants().values().stream().allMatch(t -> t == this.time())) {
            this.progress.finish(this.time());
            this.setDirty();
        }
    }

    public long skip(long ticks) {
        if (ticks <= 0 || this.executing || this.progress.advancing() || this.progress.fenced())
            throw new IllegalStateException("Busy or invalid duration");
        long end = Math.addExact(this.time(), ticks);
        if (end > Long.MAX_VALUE - Integer.MAX_VALUE)
            throw new IllegalArgumentException("Target too far");
        this.participants.validate();
        this.progress.skip(this.time(), end);
        this.participants.order().forEach(id -> this.progress.participants().put(id, this.time()));
        this.begin();
        this.setDirty();
        return end;
    }

    public boolean cancelSkip() {
        if (!this.skipping() || this.executing || this.inBatch) return false;
        if (!this.progress.participants().isEmpty() && (this.time() > this.skipStart() || this.fenced())) {
            // Cancellation stops further advancement, never discards already committed work.
            this.progress.advanceTo(this.fenced() ? this.time() + 1 : this.time());
        } else {
            this.progress.finish(this.time());
        }
        this.setDirty();
        return true;
    }

    private void advanceHistory(Program p, long end) {
        if (p.historyTicks() == 0) {
            this.drain(p, Phase.HISTORY, end, Integer.MAX_VALUE, Long.MAX_VALUE);
            return;
        }
        int limit = CausalitySettings.COMMON.scheduler.historyLimit.getValue();
        while (this.time() < end) {
            if (++this.historyWork > limit || this.serial() > limit)
                throw new IllegalStateException("History budget exceeded; increase simulation periods");
            long next = this.nextBoundary(p, end, 0);
            this.drain(p, Phase.HISTORY, next, Integer.MAX_VALUE, Long.MAX_VALUE);
            this.clock = next;
            this.runPeriods(p, next);
            Almanac.simulationProgress = (int) (100.0 * (1.0 + (double) next / p.historyTicks()));
        }
    }

    private long nextBoundary(Program p, long end, int sample) {
        long previous = this.time(), next = this.scheduler.queue.isEmpty() ? end : Math.min(end, this.scheduler.queue.first().due());
        int world = worldPeriod(p);
        if (world > 0) next = boundary(previous, next, world);
        // Pure abstract work has its own cadence, independent of player sampling.
        if (previous >= 0 && OfflineContinents.period(p) > 0 && !this.continents.known().isEmpty())
            next = SpatialSchedule.boundary(previous, next, OfflineContinents.period(p));
        if (sample > 0) for (String kind : Simulation.SPATIAL)
            if (Frames.enabled(p, kind)) next = boundary(previous, next, p.simulation().interval(kind));
        for (CalendarInterval period : p.periods())
            next = period.unit() == CalendarInterval.Unit.TICKS ? boundary(previous, next, period.amount()) : Math.min(next, period.next(previous));
        return next;
    }

    private void runPeriods(Program p, long next) {
        int offline = OfflineContinents.period(p);
        if (next > 0 && offline > 0 && next % offline == 0)
            this.continents.known().forEach((key, entry) ->
                    this.replace(new Turn.Timer("~area/continent/" + key, Math.addExact(next, 1), 0,
                            "causality:continent_active"), entry.origin()));
        int world = worldPeriod(p);
        if (world > 0 && next % world == 0) this.fire(p, Origin.WORLD, "causality:world_tick", null);
        for (CalendarInterval period : p.periods())
            if (period.matches(next)) this.fire(p, Origin.WORLD, period.signal(), null);
    }

    public void tick(Program p) {
        if (this.inBatch) throw new IllegalStateException("Reentrant settlement");
        if (this.skipping() && this.time() == this.target()) {
            this.settleBatch();
            return;
        }
        this.dispatched.clear();
        CausalitySettings.Scheduler settings = CausalitySettings.COMMON.scheduler;
        int budget = settings.maxWorkUnitsPerTick.getValue();
        long deadline = System.nanoTime() + settings.softBudgetUs.getValue() * 1000L;
        long end = this.progress.nextTarget(this.time(), p.simulation().timeScale());
        this.setDirty();
        if (end == this.time()) return;
        if (end - this.time() > 1) this.progress.advanceTo(end);
        int sample = Frames.sampled(p) && Frames.sampling(this) ? p.simulation().sampleTicks() : 0;
        // Never jump over a timer. Recalculate after every boundary: rules can replace timers.
        do {
            long next = this.nextBoundary(p, end, sample);
            if (!this.scheduler.queue.isEmpty() && this.scheduler.queue.first().due() <= next) {
                this.clock = next - 1;
                this.progress.fence(true);
                if (!this.drain(p, Phase.LIVE, next, budget, deadline)) {
                    this.progress.advanceTo(end);
                    return;
                }
                this.progress.fence(false);
                // Bound a burst even when most timers do not produce records.
                budget -= this.lastDrained;
            }
            this.clock = next;
            if (next == end && this.progress.advancing() && this.progress.participants().isEmpty())
                this.progress.finish(next);
            this.runPeriods(p, next);
            int world = worldPeriod(p);
            if (world > 0 && next % world == 0 && this.dispatched.merge("world", 1, Integer::sum) >= p.simulation().quota("world"))
                return;
            if (sample > 0 && Frames.due(p, next))
                return; // wait for Frames.commit before proceeding
        } while (this.time() < end && --budget > 0 && System.nanoTime() < deadline);
    }

    private enum Phase {
        HISTORY, LIVE
    }

    public record Origin(UUID actor, String name, String dimension, int x, int z, Geography geography, int blockX,
                         int blockZ) {
        public static final Origin WORLD = new Origin(null, "", "minecraft:overworld", 0, 0);

        public static Origin of(ServerPlayer p) {
            return new Origin(p.getUUID(), p.getGameProfile().name(), p.level().dimension().identifier().toString(),
                    p.chunkPosition().x(), p.chunkPosition().z(), null, p.getBlockX(), p.getBlockZ());
        }

        public Origin(UUID actor, String name, String dimension, int x, int z) {
            this(actor, name, dimension, x, z, null, x * 16 + 8, z * 16 + 8);
        }

        Origin located(Geography place) {
            return new Origin(this.actor, this.name, this.dimension, this.x, this.z, place, this.blockX, this.blockZ);
        }

        String owner(String scope, Simulation sim) {
            return switch (scope) {
                case "world" -> "world";
                case "dimension" -> "dimension:" + this.dimension;
                case "continent" ->
                        this.geography == null || this.geography.continent().isEmpty() ? null : "continent:" + this.geography.continent();
                case "domain" ->
                        this.geography == null || this.geography.domain().isEmpty() ? null : "domain:" + this.geography.domain();
                case "region" -> {
                    RegionProvider.Region region = sim.provider().locate(this.dimension, this.x, this.z, sim.regionChunks(), this.geography);
                    yield region == null ? null : region.key();
                }
                case "local" -> "local:" + this.dimension + "/chunk/" + this.x + "/" + this.z;
                case "player" -> this.actor == null ? null : this.actor.toString();
                default -> throw new IllegalArgumentException(scope);
            };
        }
    }
}
