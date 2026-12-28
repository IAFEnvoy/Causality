package com.iafenvoy.causality.runtime.engine;

import com.iafenvoy.causality.api.CausalityEvents;
import com.iafenvoy.causality.data.DefinitionFields;
import com.iafenvoy.causality.data.calendar.EraReform;
import com.iafenvoy.causality.data.calendar.WorldCalendar;
import com.iafenvoy.causality.data.event.condition.BuiltinCondition;
import com.iafenvoy.causality.data.event.effect.BuiltinEffect;
import com.iafenvoy.causality.data.history.HistoricalName;
import com.iafenvoy.causality.data.world.SectSite;
import com.iafenvoy.causality.runtime.storage.PlayerStore;
import com.iafenvoy.causality.util.SeededDraw;
import com.iafenvoy.saturn.data.action.EntityAction;
import com.iafenvoy.saturn.data.cost.Cost;
import com.iafenvoy.saturn.data.naming.NameAllocator;
import com.iafenvoy.saturn.data.naming.NamePool;
import com.iafenvoy.saturn.data.naming.Naming;
import com.iafenvoy.saturn.util.formula.FormulaContext;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Transaction-local outbox. No durable state or external actions until the whole chain succeeds.
 */
final class Turn {
    CausalityEvents.Request request;
    final Program plan;
    final Ledger.Origin origin;
    final long seed, time;
    final ServerPlayer player;
    final Function<String, Object> source;
    final Map<String, Object> writes = new TreeMap<>();
    final Map<String, Timer> timers = new TreeMap<>();
    final List<Entry> records = new ArrayList<>();
    final Map<Long, Map<String, String>> publications = new LinkedHashMap<>();
    final List<Runnable> actions = new ArrayList<>();
    final List<PlayerStore.Payment> payments = new ArrayList<>();
    final List<Cost> costs = new ArrayList<>();
    final Queue<Input> pending = new ArrayDeque<>();
    final StringJoiner explanations = new StringJoiner("; ");
    WorldCalendar calendar;
    WorldCalendar.Change reform;
    final WorldChanges world = new WorldChanges(this);
    final ObjectTurn objects = new ObjectTurn(this);
    final Map<Long, String> participants = new HashMap<>(), summaries = new HashMap<>();
    final Map<Long, String> titles = new HashMap<>(), levels = new HashMap<>();
    private long serial;
    private int budget = 4096;
    private String owner, rule;
    private StringJoiner detail;
    private final Map<String, Long> reads = new TreeMap<>();

    WorldCalendar.Date date() {
        WorldCalendar.Date date = this.calendar.at(this.time);
        WorldCalendar.Change change = this.calendar.latest(this.time, Long.MAX_VALUE);
        if (change != null && date.era() == change.era())
            this.reads.put("causality:era", change.source());
        return date;
    }

    void renameEra(String id) {
        WorldCalendar.Date date = this.date();
        EraReform<NamePool> policy = this.calendar.reform().orElseThrow();
        WorldCalendar.Change last = this.calendar.latest(this.time, Long.MAX_VALUE);
        if (date.era() != null) {
            long years = date.year() - date.era().startYear();
            boolean early = years < policy.minYears();
            if (last != null && last.era() == date.era() && years == policy.minYears())
                early = this.time < this.calendar.interval(policy.minYears() + "y").at(last.tick(), 1);
            if (early) {
                this.note("era unchanged: minimum interval");
                return;
            }
        }
        NameAllocator used = NameAllocator.terms();
        this.calendar.changes().forEach(c -> used.reserve(c.generated().selected()));
        String key = "era/names/v1/" + this.rule + "/" + id + "/" + this.time + "/" + this.calendar.changes().size();
        ObjectCatalog catalog = this.plan.catalog();
        Naming.Name selected = used.allocate(catalog.eraPool(), Naming.key(this.seed, key));
        HistoricalName generated = new HistoricalName(selected, catalog.naming().render(selected));
        String name = generated.frozen().localized(catalog.language());
        this.reform = new WorldCalendar.Change(this.time, this.serial, new WorldCalendar.Era(id, name, date.year()), generated);
        ArrayList<WorldCalendar.Change> entries = new ArrayList<>(this.calendar.changes());
        entries.add(this.reform);
        this.calendar = this.calendar.withChanges(entries);
        this.note("era → " + name);
        this.emit("causality:era_changed");
    }

    long serial() {
        return this.serial;
    }

    void depends(String key, long id) {
        if (id > 0) this.reads.putIfAbsent(key, id);
    }

    Turn(Program plan, Ledger.Origin origin, long seed, long time, long serial, Function<String, Object> source, ServerPlayer player) {
        this.calendar = plan.calendar();
        this.plan = plan;
        this.origin = origin;
        this.seed = seed;
        this.time = time;
        this.serial = serial;
        this.source = source;
        this.player = player;
    }

    void step() {
        if (--this.budget < 0) throw new IllegalStateException("Chain limit at " + this.rule);
    }

    void relocate(String id, SectSite site) {
        this.serial++;
        this.objects.relocate(id, site);
        this.objects.finish("normal");
        this.records.add(new Entry(this.serial, 0, "causality:sect_move", "causality:sect_move", site.key(), id, Map.copyOf(this.reads)));
    }

    void register(SectSite site) {
        this.detail = new StringJoiner(", ");
        this.serial++;
        this.objects.spawn(this.plan.catalog().type(this.plan.simulation().sectType()), site);
        if (this.objects.created() == null) return;
        this.objects.finish("normal");
        this.records.add(new Entry(this.serial, 0, "causality:sect_register", "causality:sect_register", site.key(), this.detail.toString(), Map.copyOf(this.reads)));
    }

    void run(String signal, long parent) {
        this.pending.add(new Input(signal, parent));
        while (!this.pending.isEmpty()) {
            Input input = this.pending.remove();
            for (Program.Rule candidate : this.plan.subscriptions().getOrDefault(input.signal, List.of())) {
                this.rule = candidate.id();
                this.step();
                for (String object : this.objects.select(candidate)) {
                    if (!object.isEmpty()) this.step();
                    this.owner = object.isEmpty() ? this.origin.owner(candidate.scope(), this.plan.simulation()) : "object:" + object;
                    if (this.owner == null) continue;
                    this.reads.clear();
                    this.detail = new StringJoiner(", ");
                    this.objects.begin(object);
                    if (!candidate.test().test(this)) {
                        this.explanations.add(this.rule + " skipped: " + this.detail);
                        continue;
                    }
                    this.serial++;
                    for (Consumer<Turn> effect : candidate.effects()) {
                        this.step();
                        effect.accept(this);
                    }
                    String level = candidate.level();
                    if (!level.equals("normal")) this.levels.put(this.serial, level);
                    this.objects.finish(level);
                    String log = level.equals("none") ? "" : this.summaries.getOrDefault(this.serial, this.detail.toString());
                    this.records.add(new Entry(this.serial, input.parent, this.rule, input.signal, this.owner, log, Map.copyOf(this.reads)));
                    this.explanations.add(this.rule + " matched: " + log);
                }
            }
        }
    }

    Object read(String key) {
        this.step();
        String path = this.owner + "|" + key;
        Object value = this.writes.containsKey(path) ? this.writes.get(path) : this.source.apply(path);
        if (value == null) value = this.plan.defaults().get(key);
        long revision = this.dependency(key, path);
        this.note(key + "=" + value + "@" + revision);
        return value;
    }

    private long dependency(String key, String path) {
        Object value = this.writes.containsKey(path + "@") ? this.writes.get(path + "@") : this.source.apply(path + "@");
        long version = value instanceof Long id ? id : 0;
        if (version > 0) this.reads.putIfAbsent(key, version);
        return version;
    }

    void write(String key, Object value) {
        String path = this.owner + "|" + key;
        String changed = "@" + key;
        if (this.plan.subscriptions().containsKey(changed) && !value.equals(this.read(key))) this.emit(changed);
        this.writes.put(path, value);
        this.writes.put(path + "@", this.serial);
        this.note(key + "←" + value);
    }

    Roster roster(String key) {
        this.step();
        String path = this.owner + "|" + key;
        Object value = this.writes.containsKey(path) ? this.writes.get(path) : this.source.apply(path);
        this.note("roster " + key + "@" + this.dependency(key, path));
        return Roster.parse(value == null ? "" : value.toString());
    }

    final Map<Long, Map<String, Map<String, String>>> variants = new HashMap<>();

    Set<String> languages() {
        ObjectCatalog catalog = this.plan.catalog();
        Set<String> languages = new TreeSet<>(catalog.naming().translations().languages().keySet());
        languages.add(catalog.language());
        if (this.variants.containsKey(this.serial)) languages.addAll(this.variants.get(this.serial).keySet());
        return languages;
    }

    Map<String, String> variant(long id, String language) {
        return this.variants.computeIfAbsent(id, k -> new TreeMap<>()).computeIfAbsent(language, k -> new TreeMap<>());
    }

    void publish(Map<String, String> lines) {
        if (lines.values().stream().anyMatch(s -> s.contains("{era}"))) this.date();
        Map<String, String> views = this.publications.computeIfAbsent(this.serial, k -> new TreeMap<>());
        for (Map.Entry<String, String> e : lines.entrySet()) {
            String language = this.plan.catalog().language();
            if (views.putIfAbsent(e.getKey(), this.objects.format(e.getValue(), language)) != null)
                throw new IllegalStateException("Duplicate passage: " + e.getKey());
            if (e.getValue().contains("{")) for (String code : this.languages())
                this.variant(this.serial, code).put(e.getKey(), this.objects.format(e.getValue(), code));
        }
        this.note("chronicle");
    }

    void note(String s) {
        if (this.detail.length() + s.length() > 12000)
            throw new IllegalStateException("Trace too large");
        this.detail.add(s);
    }

    void emit(String signal) {
        this.pending.add(new Input(signal, this.serial));
        this.note("emit " + signal);
    }

    void timer(String key, long delay, String signal) {
        String path = this.owner + "|" + key;
        this.timers.put(path, new Timer(path, Math.addExact(this.time, delay), this.serial, signal));
        this.note(signal == null ? "cancel " + key : key + " +" + delay + " → " + signal);
    }

    int roll(String slot, int bound) {
        int n = SeededDraw.draw(this.seed, "rules/v1/" + this.owner + "|" + this.rule + "|" + slot, bound);
        this.note(slot + "=" + n);
        return n;
    }

    FormulaContext formula(String slot) {
        if (this.player == null) throw new IllegalStateException("Online actor required");
        return new FormulaContext(Map.of(), RandomSource.create(this.roll(slot, Integer.MAX_VALUE)), this.player.registryAccess(), this.player, this.player, this.player, null, false);
    }

    FormulaContext formulaForPayment() {
        if (this.player == null) throw new IllegalStateException("Online payer required");
        return new FormulaContext(Map.of(), RandomSource.create(SeededDraw.draw(this.seed, "payment/" + this.origin.actor() + "/" + this.time, Integer.MAX_VALUE)), this.player.registryAccess(), this.player, this.player, this.player, null, false);
    }

    void payment(String operation, String key, int amount) {
        this.payments.add(new PlayerStore.Payment(operation, this.owner + "|" + key, amount));
        this.note(operation + " " + key + " " + amount);
    }

    void action(EntityAction action) {
        FormulaContext context = this.formula("action/" + this.actions.size());
        this.actions.add(() -> action.execute(this.player, context));
    }

    record Input(String signal, long parent) {
    }

    record Entry(long id, long parent, String rule, String signal, String owner, String detail,
                 Map<String, Long> reads) {
    }

    record Timer(String key, long due, long parent, String signal) {
    }

    record ReadView(Context context) implements BuiltinCondition.Evaluator {
        @Override
        public Map<String, Object> inputs() {
            return this.context.inputs();
        }

        @Override
        public String actorId() {
            return this.context.actorId();
        }

        @Override
        public boolean evaluate(BuiltinCondition condition) {
            return this.context.evaluate(condition);
        }

        @Override
        public long tick() {
            return this.context.tick();
        }

        @Override
        public String owner() {
            return this.context.owner();
        }

        @Override
        public Object fact(String local) {
            return this.context.fact(local);
        }
    }

    record Context(Turn turn, String prefix, String scope,
                   String selection) implements BuiltinEffect.Executor, BuiltinCondition.Evaluator {
        @Override
        public boolean evaluate(BuiltinCondition condition) {
            return Rules.from(this).condition(condition, 0).test(this.turn);
        }

        @Override
        public void execute(BuiltinEffect effect) {
            Rules.from(this).effect(effect, this.turn.plan.catalog(), this.scope, this.selection).accept(this.turn);
        }

        @Override
        public Map<String, Object> inputs() {
            return this.turn.request == null ? Map.of() : this.turn.request.facts();
        }

        @Override
        public String actorId() {
            if (this.turn.request != null) return this.turn.request.actorId();
            return this.turn.origin.actor() == null ? "" : "player:" + this.turn.origin.actor();
        }

        private String key(String local) {
            String key = this.prefix + DefinitionFields.local(local);
            if (!this.turn.plan.defaults().containsKey(key)) throw new IllegalArgumentException("Unknown fact " + key);
            return key;
        }

        @Override
        public long tick() {
            return this.turn.time;
        }

        @Override
        public String owner() {
            return this.turn.owner;
        }

        @Override
        public Object fact(String local) {
            return this.turn.read(this.key(local));
        }

        @Override
        public void set(String local, Object value) {
            String key = this.key(local);
            if (!this.turn.plan.defaults().get(key).getClass().isInstance(value) || value instanceof String s && s.length() > 512)
                throw new IllegalArgumentException("Invalid value for " + key);
            this.turn.write(key, value);
        }

        @Override
        public void signal(String id) {
            this.turn.emit(Identifier.parse(id).toString());
        }
    }
}
