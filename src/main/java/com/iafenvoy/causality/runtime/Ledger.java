package com.iafenvoy.causality.runtime;

import com.iafenvoy.causality.*;
import com.iafenvoy.causality.calendar.CalendarInterval;
import com.iafenvoy.causality.compat.sect.SectGeography;
import com.iafenvoy.causality.config.CausalitySettings;
import com.iafenvoy.causality.data.Almanac;
import com.iafenvoy.causality.data.Simulation;
import com.iafenvoy.causality.data.TimeScale;
import com.iafenvoy.causality.runtime.LedgerSnapshot.Point;
import com.iafenvoy.causality.runtime.LedgerSnapshot.Reform;
import com.iafenvoy.causality.runtime.LedgerSnapshot.Scheduled;
import com.iafenvoy.causality.runtime.LedgerSnapshot.Site;
import com.iafenvoy.saturn.data.cost.CostPayment;
import com.iafenvoy.saturn.data.cost.context.CostContext;
import com.mojang.serialization.Codec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.*;

public final class Ledger extends SavedData {
    public static final Codec<Ledger> CODEC = LedgerSnapshot.CODEC.xmap(Ledger::new, Ledger::savedState);
    static final SavedDataType<Ledger> TYPE = new SavedDataType<>(Causality.id("ledger"), Ledger::new, CODEC, null);

    public record Origin(UUID actor, String name, String dimension, int x, int z, Geography geography, int blockX,
                         int blockZ) {
        public Origin(UUID actor, String name, String dimension, int x, int z) {
            this(actor, name, dimension, x, z, null, x * 16 + 8, z * 16 + 8);
        }

        Origin located(Geography place) {
            return new Origin(this.actor, this.name, this.dimension, this.x, this.z, place, this.blockX, this.blockZ);
        }

        public static final Origin WORLD = new Origin(null, "", "minecraft:overworld", 0, 0);

        public static Origin of(ServerPlayer p) {
            return new Origin(p.getUUID(), p.getGameProfile().name(), p.level().dimension().identifier().toString(),
                    p.chunkPosition().x(), p.chunkPosition().z(), null, p.getBlockX(), p.getBlockZ());
        }

        String owner(String scope, Simulation sim) {
            return switch (scope) {
                case "world" -> "world";
                case "dimension" -> "dimension:" + this.dimension;
                case "continent" -> this.geography == null || this.geography.continent().isEmpty() ? null
                        : "continent:" + this.geography.continent();
                case "domain" -> this.geography == null || this.geography.domain().isEmpty() ? null
                        : "domain:" + this.geography.domain();
                case "region" -> {
                    var region = sim.provider().locate(this.dimension, this.x, this.z, sim.regionChunks(), this.geography);
                    yield region == null ? null : region.key();
                }
                case "local" -> "local:" + this.dimension + "/chunk/" + this.x + "/" + this.z;
                case "player" -> this.actor == null ? null : this.actor.toString();
                default -> throw new IllegalArgumentException(scope);
            };
        }
    }

    private Scheduler scheduler = new Scheduler();
    private OfflineContinents continents = new OfflineContinents(Map.of());

    void remember(String key, Origin origin) {
        if (this.continents.remember(key, origin)) this.setDirty();
    }
    private CompoundTag data;
    private Archive archive;
    private WorldCalendar calendar;

    public WorldCalendar calendar() {
        return this.calendar;
    }

    private ObjectStore store = new ObjectStore();
    private long clock, seed;
    private final Map<String, Site> sites = new HashMap<>();
    private final Map<String, Long> surveys = new HashMap<>();
    private List<Point> frame;

    static WorldCalendar storedCalendar(CompoundTag tag) {
        return storedCalendar(tag, tag.read("eraChanges", LedgerSnapshot.REFORMS).orElse(List.of()));
    }

    private static WorldCalendar storedCalendar(CompoundTag tag, List<Reform> changes) {
        WorldCalendar base = tag.contains("calendar")
                ? WorldCalendar.BASE_CODEC.parse(NbtOps.INSTANCE, tag.get("calendar")).getOrThrow() : WorldCalendar.DEFAULT;
        return changes.isEmpty() ? base : base.withChanges(changes.stream().map(c -> c.resolve(base)).toList());
    }

    private void commitEra(Turn t) {
        this.calendar = t.calendar;
    }

    private Journal journal;
    private boolean executing;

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
            if (!plan.simulation().tiers().isEmpty() && this.time() % plan.simulation().interval(cell.kind()) != 0) continue;
            if (cell.kind().equals("continent")) this.discover(plan, cell.key());
            if (plan.subscriptions().containsKey(signal))
                this.replace(new Turn.Timer("~area/" + (plan.simulation().sect() ? cell.kind() + "/" : "") + cell.key(), this.time() + 1,
                        0, signal), cell.origin());
        }
        this.frame = null;
        this.setDirty();
    }

    public Ledger() {
        this.data = new CompoundTag();
        this.journal = new Journal(this.data);
        this.calendar = WorldCalendar.DEFAULT;
    }

    public Ledger(CompoundTag snapshot) {
        this(LedgerSnapshot.CODEC.parse(NbtOps.INSTANCE, snapshot).getOrThrow());
    }

    private Ledger(LedgerSnapshot state) {
        this.restore(state, storedCalendar(state.records(), state.reforms()));
    }

    private void restore(LedgerSnapshot state, WorldCalendar calendar) {
        this.store = state.objects();
        this.data = state.records();
        this.clock = state.clock();
        this.seed = state.seed();
        this.frame = state.frame().orElse(null);
        this.calendar = calendar;
        this.journal = new Journal(this.data);
        this.archive = null;
        this.scheduler = state.scheduler();
        this.continents = state.continents();
        this.sites.clear();
        this.sites.putAll(state.sites());
        this.surveys.clear();
        this.surveys.putAll(state.surveys());
    }

    private LedgerSnapshot state() {
        return new LedgerSnapshot(this.clock, this.seed, this.scheduler, this.continents, Optional.ofNullable(this.frame),
                this.calendar.changes().stream().map(Reform::of).toList(), this.sites, this.surveys, this.store, this.data);
    }

    private LedgerSnapshot savedState() {
        this.journal.seal();
        return this.state();
    }

    CompoundTag exportCopy() {
        return (CompoundTag)
                LedgerSnapshot.CODEC.encodeStart(NbtOps.INSTANCE, this.state()).getOrThrow();
    }

    public CompoundTag snapshot() {
        return (CompoundTag) CODEC.encodeStart(NbtOps.INSTANCE, this).getOrThrow();
    }

    public static Ledger get() {
        return ServerRuntime.server().getDataStorage().computeIfAbsent(TYPE);
    }

    public String profile(String fallback) {
        return this.data.getStringOr("profile", fallback);
    }

    public void bind(String id, Program plan) {
        Compatibility.bind(this.data, id, plan, this.scheduler.jobs.values());
        this.setDirty();
    }

    public void bind(String id, String version) {
        if (this.data.contains("profile")) {
            if (!id.equals(this.profile("")) || !version.equals(this.data.getStringOr("version", "")))
                throw new IllegalStateException("Restore original datapack: " + id);
            return;
        }
        this.data.putString("profile", id);
        this.data.putString("version", version);
        this.setDirty();
    }

    private CompoundTag player(UUID id) {
        return this.data.getCompoundOrEmpty(id.toString());
    }

    public String credit(Program plan, UUID id, String profileName) {
        if (!plan.identity().enabled()) return profileName;
        return this.player(id).getString("name").orElseGet(() -> plan.identity().fallback().resolve(id, profileName));
    }

    public void rename(UUID id, String name) {
        CompoundTag row = this.player(id);
        if (name.equals(row.getStringOr("name", ""))) return;
        if (name.isEmpty()) row.remove("name");
        else row.putString("name", name);
        row.putLong("revision", row.getLongOr("revision", 0) + 1);
        this.data.put(id.toString(), row);
        this.setDirty();
    }

    public int withdrawRefund(ServerPlayer player) {
        if (this.executing) return 0;
        String key = "refund/" + player.getUUID();
        int current = this.data.getIntOr(key, 0);
        if (current <= 0) return 0;
        ItemStack stack = new ItemStack(Items.EMERALD, Math.min(64, current));
        int before = stack.getCount();
        this.executing = true;
        try {
            player.getInventory().add(stack);
            int paid = before - stack.getCount();
            if (paid == current) this.data.remove(key);
            else this.data.putInt(key, current - paid);
            this.setDirty();
            return paid;
        } finally {
            this.executing = false;
        }
    }

    public long count(UUID id) {
        return this.player(id).getLongOr("count", 0);
    }

    boolean started() {
        return this.data.getBooleanOr("started", false);
    }

    void begin() {
        if (!this.started()) {
            this.data.putBoolean("started", true);
            this.setDirty();
        }
    }

    public long time() {
        return this.clock;
    }

    public long serial() {
        return this.data.getLongOr("serial", 0);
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
        return this.data.contains("initialized");
    }

    public Optional<RegionalHistory> regionalHistory(String key) { return Optional.ofNullable(this.store.regions.get(key)); }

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
            this.sites.put(site.key(), Site.of(row == null ? this.serial() : row.first(), site));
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
        TreeMap<String, SectSite.Holding> latest = new TreeMap<>();
        for (SectSite.Occupancy entry : this.sects(plan))
            if (entry.site() != null)
                latest.put(entry.site().key(), new SectSite.Holding(entry.site(), entry.sect()));
        return List.copyOf(latest.values());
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
        return Optional.of(new WorldObject(id, r.type, r.name, r.region, r.parent, r.born, r.death, r.origin, r.version,
                Collections.unmodifiableMap(stats), Collections.unmodifiableMap(new TreeMap<>(r.relations)),
                Optional.ofNullable(r.generated).map(HistoricalName::frozen)));
    }

    public List<EventInstance> instances() { return this.store.editions.values().stream().sorted(Comparator.comparingLong(EventInstance::source).thenComparingLong(EventInstance::edition)).toList(); }
    public List<EventInstance> instances(Identifier series) { return this.store.instances(series); }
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
        return (includeRetired ? this.store.rows.keySet() : this.store.live.keySet()).stream()
                .sorted(Comparator.comparingLong(Long::parseLong)).map(id -> this.object(p, id).orElseThrow()).toList();
    }

    public List<Long> objectHistory(String objectId, long beforeExclusive, int limit) {
        if (beforeExclusive <= 1) return List.of();
        if (limit < 1 || limit > 512) throw new IllegalArgumentException("Expected 1..512 events");
        ArrayList<Long> result = new ArrayList<>();
        for (long i = Math.min(this.serial(), beforeExclusive - 1);
             i > 0 && result.size() < limit;
             i--) {
            CompoundTag row = this.journal.read(i);
            if (row.contains("objects") && Arrays.asList(row.getStringOr("objects", "").split(",")).contains(objectId))
                result.add(i);
        }
        return List.copyOf(result);
    }

    public Set<Long> causes(long id) {
        CompoundTag row = this.journal.read(id);
        TreeSet<Long> result = new TreeSet<>();
        long parent = row.getLongOr("parent", 0);
        if (parent > 0) result.add(parent);
        CompoundTag reads = row.getCompoundOrEmpty("reads");
        for (String key : reads.keySet()) result.add(reads.getLongOr(key, 0));
        return Collections.unmodifiableSet(result);
    }

    public String trace(long id) {
        return this.journal.read(id).toString();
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
        if (this.data.contains("initialized")) {
            if (this.data.getIntOr("protocol", 0) != 1)
                throw new IllegalStateException("Unsupported worldline protocol");
            return;
        }
        Ledger stage = new Ledger(this.exportCopy());
        stage.seed = seed;
        stage.data.putInt("protocol", 1);
        if (p.explicitCalendar()) stage.data.store("calendar", WorldCalendar.BASE_CODEC, p.calendar());
        stage.calendar = p.calendar();
        if (p.history() != null) {
            stage.data.putLong("published", 0);
            CausalitySettings.Workers w = CausalitySettings.COMMON.workers;
            List<Almanac.Page> pages = p.history().generate(seed, w.bootstrapParallelismCap.getValue(),
                    w.maxUncommittedTasks.getValue());

            try {
                if (p.historyTicks() > 0) {
                    stage.clock = -p.historyTicks();
                    stage.survey(p, sites);
                    stage.fire(p, Origin.WORLD, "causality:history_start", null);
                }
                for (Almanac.Page page : pages) {
                    stage.advanceHistory(p, -page.before());
                    CompoundTag record = new CompoundTag();
                    record.putString("chapter", page.id());
                    record.putString("text", page.choice().text());
                    CompoundTag views = new CompoundTag();
                    page.choice().views().forEach(views::putString);
                    record.put("views", views);
                    record.putLong("tick", -page.before());
                    long root = stage.serial() + 1;
                    stage.data.putLong("serial", root);
                    stage.data.put("event_" + root, record);
                    stage.index(root);
                    if (page.choice().signal() != null)
                        stage.transact(p, Origin.WORLD, page.choice().signal(), null, -page.before(), root, false);
                }
                stage.advanceHistory(p, 0);
            } finally {
                Almanac.progress = -1;
            }
        }
        stage.fire(p, Origin.WORLD, "causality:world_ready", null);
        if (p.historyTicks() > 0 && stage.serial() > CausalitySettings.COMMON.scheduler.historyLimit.getValue())
            throw new IllegalStateException("History record limit exceeded");
        stage.data.putBoolean("initialized", true);
        this.restore(stage.state(), stage.calendar);
        this.setDirty();
    }

    private void index(long id) {
        long n = this.data.getLongOr("published", 0);
        this.data.putLong("pub_" + n, id);
        this.data.putLong("published", n + 1);
    }

    private void migratePublications() {
        if (this.data.contains("published")) return;
        // Older saves stored all public text inside the event log, with a lossy 100-entry news
        // ring.
        this.data.putLong("published", 0);
        for (long i = 1; i <= this.serial(); i++) {
            CompoundTag record = this.journal.read(i);
            if (record.contains("text") || record.contains("views")) this.index(i);
        }
        this.setDirty();
    }

    public List<String> read(BookIndex index, Almanac catalog) {
        return this.read(index, catalog, null);
    }

    public List<String> read(BookIndex index, Almanac catalog, String language) {
        if (!index.valid() || !catalog.authors().containsKey(index.author().toString()))
            return List.of();
        if (this.archive == null) {
            this.migratePublications();
            this.archive = new Archive();
            long count = this.data.getLongOr("published", 0);
            for (long i = 0; i < count; i++) {
                long id = this.data.getLongOr("pub_" + i, 0);
                this.archive.append(id, this.journal.read(id), catalog.primary());
            }
        }
        return this.archive.read(index, this.time(), this.data.contains("calendar") ? this.calendar : null, language);
    }

    // External notifications cannot be rejected like interactive choices. Keep them in arrival
    // order
    // behind all already due timers, even if the save happens halfway through a frame.
    void receive(Program p, ServerPlayer player, String signal) {
        if (!p.subscriptions().containsKey(signal)) return;
        Origin origin = Origin.of(player);
        if (!this.data.contains("fence") && !this.executing) {
            this.fire(p, origin, signal, player);
            return;
        }
        long seq = this.data.getLongOr("inputSeq", 0) + 1;
        this.data.putLong("inputSeq", seq);
        String key = "~input/" + String.format(Locale.ROOT, "%019d", seq);
        long due = this.time() + (this.executing && this.data.contains("fence") ? 2 : 1);
        this.replace(new Turn.Timer(key, due, this.executing ? this.serial() : 0, signal), origin);
        this.setDirty();
    }

    public String fire(Program p, Origin o, String signal, ServerPlayer player) {
        if (player != null && !player.getUUID().equals(o.actor))
            throw new IllegalArgumentException("Actor mismatch");
        if (this.data.contains("fence")) throw new IllegalStateException("Finishing scheduled work");
        return this.transact(p, o, signal, player, this.time(), 0, false);
    }

    public String explain(Program p, Origin o, String signal, ServerPlayer player) {
        return this.transact(p, o, signal, player, this.time(), 0, true);
    }

    private String transact(Program p, Origin o, String signal, ServerPlayer actor, long tick, long parent, boolean dry) {
        return this.transact(p, o, signal, actor, tick, parent, dry, null);
    }

    private String transact(Program p, Origin o, String signal, ServerPlayer actor, long tick, long parent, boolean dry,
                            String objectId) {
        return this.transact(p, o, signal, actor, tick, parent, dry, objectId, null);
    }

    private String transact(Program p, Origin o, String signal, ServerPlayer actor, long tick, long parent, boolean dry, String objectId,
                            SectSite site) {
        if (this.executing) throw new IllegalStateException("Reentrant signal");
        this.executing = true;
        try {
            CompoundTag facts = this.data.getCompoundOrEmpty("state");
            CompoundTag row = o.actor == null ? new CompoundTag() : this.player(o.actor);
            CompoundTag legacy = row.getCompoundOrEmpty("facts");
            Turn t = new Turn(p, o, this.seed, tick, this.serial(), key -> {
                if (key.endsWith("@")) return facts.getLongOr(key, 0);
                String local = key.substring(key.indexOf('|') + 1);
                if (!facts.contains(key))
                    return key.startsWith(o.actor + "|") && legacy.contains(local) ? legacy.getBooleanOr(local, false)
                            : null;
                Object type = p.defaults().get(local);
                if (type instanceof Boolean) return facts.getBooleanOr(key, false);
                if (type instanceof Integer) return facts.getIntOr(key, 0);
                return facts.getStringOr(key, "");
            }, actor);
            t.calendar = this.calendar;
            t.objects.bind(this.store);
            if (objectId != null && objectId.startsWith("~instance/")) t.world.due(objectId);
            else t.objects.addressed = objectId;
            if (site == null) t.run(signal, parent);
            else t.register(site);
            t.world.validateDeadline();
            if (dry || t.records.isEmpty()) return t.explanations.toString();
            if (!t.payments.isEmpty()) new Escrow().settle(this.data, t);
            if (!t.costs.isEmpty()) {
                CostPayment payment = CostPayment.of(CostContext.of(actor, t.formulaForPayment(), signal));
                if (payment.price(t.costs).isPresent() || payment.settleExact().getFailure().isPresent())
                    throw new IllegalStateException("Payment refused: " + signal);
            }
            t.objects.commit();
            if (t.reform != null) this.commitEra(t);
            t.writes.forEach((k, v) -> {
                if (v instanceof Boolean b) facts.putBoolean(k, b);
                else if (v instanceof Integer i) facts.putInt(k, i);
                else if (v instanceof Long l) facts.putLong(k, l);
                else facts.putString(k, (String) v);
            });
            this.data.put("state", facts);
            long count = row.getLongOr("count", 0);
            for (Turn.Entry entry : t.records) {
                HashMap<String, Long> dependencies = new HashMap<>();
                entry.reads().forEach((key, id) -> {
                    if (id < entry.id()) dependencies.put(key, id);
                });
                Optional<UUID> participant = Optional.ofNullable(o.actor);
                Optional<String> credit = participant.map(id -> this.credit(p, id, o.name));
                if (participant.isPresent()) row.putLong("record_" + ++count, entry.id());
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
                var variants = t.variants.getOrDefault(entry.id(), Map.of());
                variants.forEach((language, texts) -> texts.replaceAll((key, text) -> key.equals("title") ? text : text
                        .replace("{era}", this.calendar.eraLabel(tick, entry.id(), language)).replace("{name}", credit.orElse(""))));
                JournalEntry record = new JournalEntry(entry.rule(), entry.parent(), entry.signal(), entry.owner(), tick, entry.detail(),
                        dependencies, Optional.ofNullable(t.participants.get(entry.id())),
                        Optional.ofNullable(t.titles.get(entry.id())), Optional.ofNullable(t.levels.get(entry.id())),
                        Optional.ofNullable(o.geography), participant, participant.map(id -> row.getLongOr("revision", 0)),
                        credit, views, variants);
                CompoundTag r = (CompoundTag)
                        JournalEntry.CODEC.encodeStart(NbtOps.INSTANCE, record).getOrThrow();
                if (views.isPresent()) {
                    this.migratePublications();
                    this.index(entry.id());
                    if (this.archive != null) this.archive.append(entry.id(), r, p.history().primary());
                }
                if (entry.owner().equals("world") && p.simulation().regionalHistory().isPresent()) {
                    var signalId = Identifier.tryParse(entry.signal());
                    if (signalId != null && p.simulation().regionalHistory().get().tracks(signalId))
                        this.store.milestones.add(new RegionalHistory.Milestone(tick, entry.id(), signalId));
                }
                this.data.put("event_" + entry.id(), r);
                this.data.putLong("serial", entry.id());
            }
            if (o.actor != null) {
                row.putLong("count", count);
                this.data.put(o.actor.toString(), row);
            }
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

    public int failures() { return this.scheduler.failures.size(); }

    public String failedJobs(long after) {
        StringJoiner lines = new StringJoiner("\n");
        this.scheduler.failures.tailMap(after, false).values().stream().limit(20).forEach(f ->
                lines.add("#" + f.id() + " " + f.key() + " " + f.original().signal() + " tick=" + f.tick()
                        + " retries=" + f.retries() + (f.stale() ? " superseded" : "")));
        return lines.length() == 0 ? "No failed jobs" : lines.toString();
    }

    public String inspectFailure(long id) { return Objects.toString(this.scheduler.failures.get(id), "Unknown failure #" + id); }

    public boolean resolveFailure(Program plan, long id, boolean retry) {
        var f = this.scheduler.failures.get(id);
        if (f == null || this.executing || this.fenced() || this.skipping()) return false;
        Scheduled timer = f.original();
        if (retry && (f.stale() || this.scheduler.jobs.containsKey(f.key()) || !plan.subscriptions().containsKey(timer.signal()))) return false;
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
        this.transact(p, origin, timer.signal(), id == null || phase == Phase.HISTORY ? null
                : ServerRuntime.server().getPlayerList().getPlayer(id), tick, timer.parent(), false, key.startsWith("~instance/") ? key : objectId);
        boolean matched = this.serial() > before;
        this.scheduler.log(tick, key, matched ? "execute" : "unmatched", matched ? before + 1 : 0, timer.parent(), timer);
    }

    private final Map<String, Integer> dispatched = new HashMap<>();
    private int lastDrained;

    private enum Phase {
        HISTORY, LIVE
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
        return this.data.getLongOr("advanceTo", this.time());
    }

    boolean fenced() {
        return this.data.contains("fence");
    }

    long skipStart() {
        return this.data.getLongOr("skipStart", this.time());
    }

    public boolean skipping() {
        return this.data.getBooleanOr("skipping", false);
    }

    public long skip(long ticks) {
        if (ticks <= 0 || this.executing || this.data.contains("advanceTo") || this.data.contains("fence"))
            throw new IllegalStateException("Busy or invalid duration");
        long end = Math.addExact(this.time(), ticks);
        if (end > Long.MAX_VALUE - Integer.MAX_VALUE)
            throw new IllegalArgumentException("Target too far");
        this.data.putLong("advanceTo", end);
        this.data.putLong("skipStart", this.time());
        this.data.putBoolean("skipping", true);
        this.begin();
        this.setDirty();
        return end;
    }

    public boolean cancelSkip() {
        if (!this.skipping() || this.executing) return false;
        this.data.remove("skipping");
        this.data.remove("skipStart");
        this.data.remove("advanceTo");
        // A partly committed instant must finish even on cancellation.
        if (this.data.contains("fence")) this.data.putLong("advanceTo", this.time() + 1);
        this.setDirty();
        return true;
    }

    private static long boundary(long now, long end, long period) {
        long delta = period - Math.floorMod(now, period);
        return delta < end - now ? now + delta : end;
    }

    private int historyWork;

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
            this.journal.seal();
            Almanac.progress = (int) (100.0 * (1.0 + (double) next / p.historyTicks()));
        }
    }

    private static int worldPeriod(Program p) {
        return p.subscriptions().containsKey("causality:world_tick") ? p.simulation().interval("world") : 0;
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

    private long nextTarget(TimeScale scale) {
        if (this.data.contains("advanceTo")) return this.target();
        long total = this.data.getLongOr("fraction", 0) + scale.rate();
        if (scale.divisor() != 1) this.data.putLong("fraction", total % scale.divisor());
        return Math.addExact(this.time(), total / scale.divisor());
    }

    public void tick(Program p) {
        this.dispatched.clear();
        CausalitySettings.Scheduler settings = CausalitySettings.COMMON.scheduler;
        int budget = settings.maxWorkUnitsPerTick.getValue();
        long deadline = System.nanoTime() + settings.softBudgetUs.getValue() * 1000L;
        long end = this.nextTarget(p.simulation().timeScale());
        this.setDirty();
        if (end == this.time()) return;
        if (end - this.time() > 1) this.data.putLong("advanceTo", end);
        int sample = Frames.sampled(p) && Frames.sampling(this) ? p.simulation().sampleTicks() : 0;
        // Never jump over a timer. Recalculate after every boundary: rules can replace timers.
        do {
            long next = this.nextBoundary(p, end, sample);
            if (!this.scheduler.queue.isEmpty() && this.scheduler.queue.first().due() <= next) {
                this.clock = next - 1;
                this.data.putBoolean("fence", true);
                if (!this.drain(p, Phase.LIVE, next, budget, deadline)) {
                    this.data.putLong("advanceTo", end);
                    return;
                }
                this.data.remove("fence");
                // Bound a burst even when most timers do not produce records.
                budget -= this.lastDrained;
            }
            this.clock = next;
            if (next == end && this.data.contains("advanceTo")) {
                this.data.remove("advanceTo");
                this.data.remove("skipping");
                this.data.remove("skipStart");
            }
            this.runPeriods(p, next);
            int world = worldPeriod(p);
            if (world > 0 && next % world == 0 && this.dispatched.merge("world", 1, Integer::sum) >= p.simulation().quota("world")) return;
            if (sample > 0 && Frames.due(p, next))
                return; // wait for Frames.commit before proceeding
        } while (this.time() < end && --budget > 0 && System.nanoTime() < deadline);
    }
}
