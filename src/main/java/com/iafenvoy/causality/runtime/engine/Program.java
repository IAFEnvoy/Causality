package com.iafenvoy.causality.runtime.engine;

import com.iafenvoy.causality.api.RuleApi;
import com.iafenvoy.causality.data.ProfileDefinition;
import com.iafenvoy.causality.data.calendar.CalendarDefinition;
import com.iafenvoy.causality.data.calendar.CalendarInterval;
import com.iafenvoy.causality.data.calendar.EraReform;
import com.iafenvoy.causality.data.calendar.WorldCalendar;
import com.iafenvoy.causality.data.event.EventDefinition;
import com.iafenvoy.causality.data.event.effect.SucceedSectEffect;
import com.iafenvoy.causality.data.event.selector.AllSelector;
import com.iafenvoy.causality.data.event.selector.OneSelector;
import com.iafenvoy.causality.data.event.selector.PairSelector;
import com.iafenvoy.causality.data.history.Almanac;
import com.iafenvoy.causality.data.history.HistoryDefinition;
import com.iafenvoy.causality.data.simulation.Simulation;
import com.iafenvoy.causality.data.simulation.SimulationDefinition;
import com.iafenvoy.causality.registry.CausalityDatapackRegistries;
import com.iafenvoy.causality.registry.CausalityResourceKeys;
import com.iafenvoy.saturn.data.naming.NamePool;
import com.iafenvoy.saturn.data.trigger.Trigger;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static com.iafenvoy.causality.data.DefinitionFields.local;

/**
 * Compile once. Each rule closes over validated, scoped keys rather than raw JSON.
 */
public record Program(ProfileDefinition.Identity identity, Map<String, Object> defaults,
                      Map<String, List<Rule>> subscriptions, String version, Almanac history, Simulation simulation,
                      Map<String, Trigger> triggers, Set<String> choices, boolean explicitCalendar,
                      WorldCalendar calendar, List<CalendarInterval> periods, long historyTicks, ObjectCatalog catalog,
                      Compatibility.Manifest manifest, Map<Identifier, Map<String, String>> inputs) {
    public Result evaluate(Map<String, Object> previous, String input) {
        HashMap<String, Object> facts = new HashMap<>(previous);
        Turn turn = new Turn(this, new Ledger.Origin(new UUID(0, 0), "", "minecraft:overworld", 0, 0), 0, 0, 0, facts::get, null);
        turn.objects.bind(new ObjectStore());
        turn.run(input, 0);
        facts.putAll(turn.writes);
        return new Result(Map.copyOf(facts), turn.records.stream().map(Turn.Entry::rule).toList());
    }

    public static Program load(HolderLookup.Provider lookup, Identifier profile) {
        return compile(CausalityDatapackRegistries.get(lookup, CausalityResourceKeys.PROFILE, profile), lookup);
    }

    public static Program compile(ProfileDefinition profile, HolderLookup.Provider lookup) {
        ContentFingerprint inputs = new ContentFingerprint(lookup);
        inputs.add("profile", ProfileDefinition.CODEC, profile);
        WorldCalendar calendar = profile.calendar().map(holder -> {
            CalendarDefinition definition = holder.value();
            inputs.add("calendar", CalendarDefinition.CODEC, definition);
            definition.reform().map(EraReform::names).ifPresent(pool -> inputs.add("era_pool/" + pool.getRegisteredName(), NamePool.CODEC, pool.value()));
            return definition.resolve();
        }).orElse(WorldCalendar.DEFAULT);
        ObjectCatalog catalog = ObjectCatalog.load(profile, inputs, calendar);
        Set<CalendarInterval> periods = new TreeSet<>(Comparator.comparingLong((CalendarInterval p) -> p.at(0, 1)).thenComparing(CalendarInterval::signal));
        ProfileDefinition.History h = profile.history();
        long historyTicks = h.simulation().map(sim -> calendar.before(sim.duration())).orElse(0L);
        if (historyTicks > 0 && !h.enabled())
            throw new IllegalArgumentException("Continuous simulation requires history");
        Almanac history = null;
        if (h.enabled()) {
            Holder<HistoryDefinition> reference = h.definition().orElseThrow(() -> new IllegalArgumentException("Missing history definition"));
            HistoryDefinition def = reference.value();
            inputs.add("history", HistoryDefinition.CODEC, def);
            history = def.resolve(reference.getRegisteredName(), calendar, historyTicks > 0);
            for (Almanac.Chapter chapter : history.chapters())
                if (historyTicks > 0 && chapter.before() > historyTicks)
                    throw new IllegalArgumentException("Chapter before history start: " + chapter.id());
        }
        Simulation simulation = Simulation.DEFAULT;
        if (profile.simulation().isPresent()) {
            SimulationDefinition def = profile.simulation().get().value();
            inputs.add("simulation", SimulationDefinition.CODEC, def);
            simulation = def.resolve();
            simulation.regionalHistory().ifPresent(policy -> calendar.interval(policy.every()).delay(0));
            if (simulation.sectType() != null) {
                catalog.type(simulation.sectType());
                if (historyTicks <= 0)
                    throw new IllegalArgumentException("sect_type requires continuous history");
            }
        }
        Map<String, Trigger> triggers = new TreeMap<>();
        profile.triggers().forEach((key, trigger) -> {
            String signal = key.toString();
            if (triggers.put(signal, trigger) != null)
                throw new IllegalArgumentException("Duplicate trigger " + signal);
        });
        Set<String> choices = new TreeSet<>();
        for (Identifier choice : profile.choices()) {
            String signal = choice.toString();
            if (signal.startsWith("causality:"))
                throw new IllegalArgumentException("Reserved choice " + signal);
            choices.add(signal);
        }
        RuleDiagnostics.validate(profile, catalog, history, calendar, simulation);
        Map<String, Object> defaults = new TreeMap<>();
        Map<String, List<Rule>> index = new TreeMap<>();
        for (Holder<EventDefinition> ref : profile.entries()) {
            Identifier id = ref.unwrapKey().orElseThrow().identifier();
            EventDefinition event = ref.value();
            inputs.add(id.toString(), EventDefinition.CODEC, event);
            String at = id.toString();
            try {
                EventDefinition.Scope scope = event.scope();
                String kind = scope.kind();
                String selection = "one";
                RuleApi.Selector selector = null;
                if (kind.equals("object")) {
                    kind = catalog.type(scope.type().orElseThrow().getRegisteredName()).id();
                    selection = scope.selection();
                    if (!(scope.select() instanceof OneSelector || scope.select() instanceof PairSelector || scope.select() instanceof AllSelector))
                        selector = scope.select();
                } else if (!Set.of("player", "world", "dimension", "region", "local", "continent", "domain")
                        .contains(kind)) throw new IllegalArgumentException(kind);
                if ((kind.equals("continent") || kind.equals("domain")) && !simulation.sect())
                    throw new IllegalArgumentException("Geographic scope requires sect:atlas");
                String prefix = id + "#";
                event.facts().forEach((key1, value) -> defaults.put(prefix + local(key1), value.raw()));
                Rules compiler = new Rules(prefix, defaults, history, calendar);
                Set<String> seen = new HashSet<>();
                for (EventDefinition.Rule r : event.rules()) {
                    String key = prefix + local(r.id());
                    at = key;
                    if (!seen.add(key)) throw new IllegalArgumentException("Duplicate " + key);
                    String level = r.level();
                    if (!Set.of("none", "summary", "normal", "major", "legendary").contains(level))
                        throw new IllegalArgumentException("Unknown record level");
                    List<Consumer<Turn>> effects = new ArrayList<>();
                    for (RuleApi.Effect effect : r.then()) {
                        if (effect instanceof SucceedSectEffect && !kind.equals(simulation.sectType()))
                            throw new IllegalArgumentException("succeed_sect requires the configured sect_type");
                        effects.add(compiler.effect(effect, catalog, kind, selection));
                    }
                    if (effects.isEmpty()) throw new IllegalArgumentException("Empty " + key);
                    Predicate<Turn> test = r.when().isPresent() ? compiler.condition(r.when().get(), 0) : t -> true;
                    if ((r.on().isPresent() ? 1 : 0) + (r.changed().isPresent() ? 1 : 0) + (r.every().isPresent() ? 1 : 0)
                            != 1)
                        throw new IllegalArgumentException("Expected one of on, changed, every: " + key);
                    String on;
                    if (r.every().isPresent()) {
                        if (!kind.equals("world") && !kind.contains(":"))
                            throw new IllegalArgumentException("every requires world or object scope");
                        CalendarInterval period = calendar.interval(r.every().get());
                        period.delay(0);
                        periods.add(period);
                        on = period.signal();
                    } else
                        on = r.on().map(Identifier::toString).orElseGet(() -> "@" + compiler.key(r.changed().orElseThrow()));
                    index.computeIfAbsent(on, k -> new ArrayList<>()).add(new Rule(key, kind, selection, selector, level, test, List.copyOf(effects)));
                }
            } catch (RuntimeException ex) {
                throw new IllegalArgumentException("Event " + at + ": " + ex.getMessage(), ex);
            }
        }
        for (ObjectCatalog.Type type : catalog.types().values())
            for (ObjectCatalog.Growth growth : type.growth().values())
                if (growth.signal() != null && !index.containsKey(growth.signal()))
                    throw new IllegalArgumentException("Unbound threshold signal " + growth.signal());
        index.replaceAll((k, v) -> v.stream().sorted(Comparator.comparing(Rule::id)).toList());
        for (String signal : choices)
            if (!index.containsKey(signal))
                throw new IllegalArgumentException("Unbound choice " + signal);
        for (String signal : triggers.keySet())
            if (!index.containsKey(signal))
                throw new IllegalArgumentException("Unbound trigger " + signal);
        profile.inputs().forEach((id, schema) -> {
            if (id.getNamespace().equals("causality") || !index.containsKey(id.toString()))
                throw new IllegalArgumentException("Invalid external signal " + id);
            schema.forEach((key, type) -> {
                local(key);
                if (!Set.of("string", "boolean", "long", "int").contains(type))
                    throw new IllegalArgumentException("Unknown input type " + type);
            });
        });
        return new Program(profile.identity(), Map.copyOf(defaults), Map.copyOf(index), inputs.version(), history, simulation, Collections.unmodifiableMap(triggers), Collections.unmodifiableSet(choices), profile.calendar().isPresent(), calendar, List.copyOf(periods), historyTicks, catalog, inputs.manifest(defaults, index.keySet()), Map.copyOf(profile.inputs()));
    }

    record Rule(String id, String scope, String selection, RuleApi.Selector selector, String level,
                Predicate<Turn> test, List<Consumer<Turn>> effects) {
    }

    public record Result(Map<String, Object> facts, List<String> trace) {
    }
}
