package com.iafenvoy.causality.runtime;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.iafenvoy.causality.WorldCalendar;
import com.iafenvoy.causality.RuleApi;
import com.iafenvoy.causality.registry.CausalityRegistries;
import com.iafenvoy.causality.calendar.CalendarInterval;
import com.iafenvoy.causality.calendar.EraReform;
import com.iafenvoy.causality.data.*;
import com.iafenvoy.causality.registry.CausalityDatapackRegistries;
import com.iafenvoy.causality.registry.CausalityResourceKeys;
import com.iafenvoy.saturn.data.naming.NamePool;
import com.iafenvoy.saturn.data.trigger.Trigger;
import com.iafenvoy.saturn.registry.SaturnRegistries;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static com.iafenvoy.causality.data.DefinitionFields.local;
import static com.iafenvoy.causality.data.DefinitionFields.scalar;

/**
 * Compile once. Each rule closes over validated, scoped keys rather than raw JSON.
 */
public record Program(ProfileDefinition.Identity identity, Map<String, Object> defaults,
                      Map<String, List<Rule>> subscriptions,
                      String version, Almanac history, Simulation simulation, Map<String, Trigger> triggers,
                      Set<String> choices,
                      boolean explicitCalendar, WorldCalendar calendar, List<CalendarInterval> periods,
                      long historyTicks,
                      ObjectCatalog catalog, Compatibility.Manifest manifest) {
    record Rule(String id, String scope, String selection, RuleApi.Selector selector, String level, Predicate<Turn> test,
                List<Consumer<Turn>> effects) {
    }

    public record Result(Map<String, Object> facts, List<String> trace) {
    }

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

    static <T> JsonElement encode(RegistryOps<JsonElement> ops, Codec<T> codec, T definition) {
        return codec.encodeStart(ops, definition).getOrThrow(IllegalArgumentException::new);
    }

    public static Program compile(ProfileDefinition profile, HolderLookup.Provider lookup) {
        var ops = lookup.createSerializationContext(JsonOps.INSTANCE);
        JsonObject inputs = new JsonObject();
        inputs.add("profile", encode(ops, ProfileDefinition.CODEC, profile));
        WorldCalendar calendar = profile.calendar().map(holder -> {
            CalendarDefinition definition = holder.value();
            inputs.add("calendar", encode(ops, CalendarDefinition.CODEC, definition));
            definition.reform().map(EraReform::names).ifPresent(pool ->
                    inputs.add("era_pool/" + pool.getRegisteredName(), encode(ops, NamePool.CODEC, pool.value())));
            return definition.resolve();
        }).orElse(WorldCalendar.DEFAULT);
        ObjectCatalog catalog = ObjectCatalog.load(profile, inputs, ops, calendar);
        TreeSet<CalendarInterval> periods = new TreeSet<>(Comparator.comparingLong((CalendarInterval p) -> p.at(0, 1))
                .thenComparing(CalendarInterval::signal));
        ProfileDefinition.History h = profile.history();
        long historyTicks = h.simulation().map(sim -> calendar.before(sim.duration())).orElse(0L);
        if (historyTicks > 0 && !h.enabled())
            throw new IllegalArgumentException("Continuous simulation requires history");
        Almanac history = null;
        if (h.enabled()) {
            var reference = h.definition().orElseThrow(() -> new IllegalArgumentException("Missing history definition"));
            HistoryDefinition def = reference.value();
            inputs.add("history", encode(ops, HistoryDefinition.CODEC, def));
            history = def.resolve(reference.getRegisteredName(), calendar, historyTicks > 0);
            for (Almanac.Chapter chapter : history.chapters())
                if (historyTicks > 0 && chapter.before() > historyTicks)
                    throw new IllegalArgumentException("Chapter before history start: " + chapter.id());
        }
        Simulation simulation = Simulation.DEFAULT;
        if (profile.simulation().isPresent()) {
            SimulationDefinition def = profile.simulation().get().value();
            inputs.add("simulation", encode(ops, SimulationDefinition.CODEC, def));
            simulation = def.resolve();
            simulation.regionalHistory().ifPresent(policy -> calendar.interval(policy.every()).delay(0));
            if (simulation.sectType() != null) {
                catalog.type(simulation.sectType());
                if (historyTicks <= 0)
                    throw new IllegalArgumentException("sect_type requires continuous history");
            }
        }
        Almanac historyForTriggers = history;
        TreeMap<String, Trigger> triggers = new TreeMap<>();
        profile.triggers().entrySet().forEach(e -> {
            String signal = e.getKey().toString();
            Trigger trigger = new Rules("", Map.of(), lookup, historyForTriggers, calendar).decode(
                    SaturnRegistries.TRIGGER_TYPE, Trigger.CODEC, e.getValue());
            if (triggers.put(signal, trigger) != null)
                throw new IllegalArgumentException("Duplicate trigger " + signal);
        });
        TreeSet<String> choices = new TreeSet<>();
        for (Identifier choice : profile.choices()) {
            String signal = choice.toString();
            if (signal.startsWith("causality:"))
                throw new IllegalArgumentException("Reserved choice " + signal);
            choices.add(signal);
        }
        RuleDiagnostics.validate(profile, catalog, lookup, history, calendar, simulation);
        Map<String, Object> defaults = new TreeMap<>();
        Map<String, List<Rule>> index = new TreeMap<>();
        for (var ref : profile.entries()) {
            Identifier id = ref.unwrapKey().orElseThrow().identifier();
            if (inputs.has(id.toString()))
                throw new IllegalArgumentException("Duplicate event " + id);
            EventDefinition event = ref.value();
            inputs.add(id.toString(), encode(ops, EventDefinition.CODEC, event));
            String at = id.toString();
            try {
                EventDefinition.Scope scope = event.scope();
                String kind = scope.kind();
                String selection = "one";
                RuleApi.Selector selector = null;
                if (kind.equals("object")) {
                    kind = catalog.type(scope.type().orElseThrow().getRegisteredName()).id();
                    selector = new Rules(id + "#", defaults, lookup, history, calendar)
                            .extension(CausalityRegistries.SELECTOR_TYPE, scope.select());
                    if (selector instanceof Rules.BuiltinSelector builtin) {
                        selection = builtin.selection();
                        selector = null;
                    }
                    if (!Set.of("one", "pair", "all").contains(selection))
                        throw new IllegalArgumentException("Unknown object selection");
                } else if (!Set.of("player", "world", "dimension", "region", "local", "continent", "domain")
                        .contains(kind)) throw new IllegalArgumentException(kind);
                if ((kind.equals("continent") || kind.equals("domain")) && !simulation.sect())
                    throw new IllegalArgumentException("Geographic scope requires sect:atlas");
                String prefix = id + "#";
                event.facts().entrySet().forEach(e -> defaults.put(prefix + local(e.getKey()), scalar(e.getValue())));
                Rules compiler = new Rules(prefix, defaults, lookup, history, calendar);
                Set<String> seen = new HashSet<>();
                for (EventDefinition.Rule r : event.rules()) {
                    String key = prefix + local(r.id());
                    at = key;
                    if (!seen.add(key)) throw new IllegalArgumentException("Duplicate " + key);
                    String level = r.level();
                    if (!Set.of("none", "summary", "normal", "major", "legendary").contains(level))
                        throw new IllegalArgumentException("Unknown record level");
                    ArrayList<Consumer<Turn>> effects = new ArrayList<>();
                    for (JsonObject effect : r.then()) {
                        if ("causality:succeed_sect".equals(DefinitionFields.signal(effect.get("type"))) && !kind.equals(simulation.sectType()))
                            throw new IllegalArgumentException("succeed_sect requires the configured sect_type");
                        effects.add(compiler.effect(effect, catalog, kind, selection));
                    }
                    if (effects.isEmpty()) throw new IllegalArgumentException("Empty " + key);
                    Predicate<Turn> test = r.when().isPresent() ? compiler.condition(r.when().get(), 0) : t -> true;
                    if (r.when().isPresent()) compiler.validateCondition(r.when().get(), catalog, kind, selection, 0);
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
                    index.computeIfAbsent(on, k -> new ArrayList<>())
                            .add(new Rule(key, kind, selection, selector, level, test, List.copyOf(effects)));
                }
            } catch (RuntimeException ex) {
                throw new IllegalArgumentException("Event " + at + ": " + ex.getMessage(), ex);
            }
        }
        for (ObjectCatalog.Type type : catalog.types().values())
            for (ObjectCatalog.Growth growth : type.growth().values()) {
                if (growth.signal() != null && !index.containsKey(growth.signal()))
                    throw new IllegalArgumentException("Unbound threshold signal " + growth.signal());
            }
        index.replaceAll((k, v) -> v.stream().sorted(Comparator.comparing(Rule::id)).toList());
        for (String signal : choices)
            if (!index.containsKey(signal))
                throw new IllegalArgumentException("Unbound choice " + signal);
        for (String signal : triggers.keySet())
            if (!index.containsKey(signal))
                throw new IllegalArgumentException("Unbound trigger " + signal);
        return new Program(profile.identity(), Map.copyOf(defaults), Map.copyOf(index),
                fingerprint(inputs), history, simulation, Collections.unmodifiableMap(triggers), Collections.unmodifiableSet(choices),
                profile.calendar().isPresent(), calendar, List.copyOf(periods), historyTicks, catalog, Compatibility.describe(inputs, defaults, index.keySet()));
    }

    static String fingerprint(JsonObject inputs) {
        try {
            byte[] bytes = canonical(inputs).toString().getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static JsonElement canonical(JsonElement value) {
        if (value instanceof JsonObject object) {
            JsonObject sorted = new JsonObject();
            new TreeSet<>(object.keySet()).forEach(k -> sorted.add(k, canonical(object.get(k))));
            return sorted;
        }
        if (value instanceof JsonArray input) {
            JsonArray array = new JsonArray();
            input.forEach(item -> array.add(canonical(item)));
            return array;
        }
        return value;
    }
}
