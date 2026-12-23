package com.iafenvoy.causality.runtime;

import com.google.gson.JsonObject;
import com.iafenvoy.causality.data.DataCodecs;
import com.mojang.serialization.DataResult;
import com.google.gson.JsonElement;
import com.iafenvoy.causality.Causality;
import net.neoforged.neoforge.registries.RegisterEvent;
import com.iafenvoy.causality.registry.CausalityResourceKeys;
import net.minecraft.util.ExtraCodecs;
import com.google.gson.JsonPrimitive;
import com.iafenvoy.causality.Geography;
import com.iafenvoy.causality.RuleApi;
import com.iafenvoy.causality.registry.CausalityRegistries;
import com.mojang.serialization.MapCodec;
import com.iafenvoy.causality.WorldCalendar;
import com.iafenvoy.causality.data.Almanac;
import com.iafenvoy.saturn.data.action.EntityAction;
import com.iafenvoy.saturn.data.condition.EntityCondition;
import com.iafenvoy.saturn.data.cost.Cost;
import com.iafenvoy.saturn.data.naming.CompiledNamePool;
import com.iafenvoy.saturn.registry.SaturnRegistries;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static com.iafenvoy.causality.data.DefinitionFields.*;

public record Rules(String prefix, Map<String, Object> defaults, HolderLookup.Provider lookup, Almanac history,
             WorldCalendar calendar) {
    @FunctionalInterface
    interface ConditionCompiler<T> { Predicate<Turn> compile(Rules rules, T value, int depth); }
    @FunctionalInterface
    interface EffectCompiler<T> { Consumer<Turn> compile(Rules rules, T value, ObjectCatalog catalog, String kind, String selection); }

    @FunctionalInterface
    interface ConditionScope<T> { void validate(T value, ObjectCatalog catalog, String kind, String selection); }

    /** Decoded operands retain the compiler bound by their registered codec. */
    record BoundCondition<T>(T value, ConditionCompiler<T> compiler, List<JsonObject> children,
                             boolean singleChild, ConditionScope<T> scope) implements RuleApi.Condition {
        Predicate<Turn> compile(Rules rules, int depth) { return this.compiler.compile(rules, this.value, depth); }
        public boolean test(RuleApi.Read context) {
            Turn.Context current = ((Turn.ReadView) context).context();
            return this.compile(from(current), 0).test(current.turn());
        }
    }

    record BoundEffect<T>(T value, EffectCompiler<T> compiler, List<SignalReference> signals,
                          boolean sectOnly) implements RuleApi.Effect {
        Consumer<Turn> compile(Rules rules, ObjectCatalog catalog, String kind, String selection) {
            return this.compiler.compile(rules, this.value, catalog, kind, selection);
        }
        public void apply(RuleApi.Write context) {
            Turn.Context current = (Turn.Context) context;
            Turn turn = current.turn();
            Program.Rule rule = turn.plan.subscriptions().values().stream().flatMap(List::stream)
                    .filter(candidate -> candidate.id().startsWith(current.prefix())).findFirst().orElseThrow();
            this.compile(from(current), turn.plan.catalog(), rule.scope(), rule.selection()).accept(turn);
        }
    }

    record SignalReference(String path, String signal) {}

    record BuiltinSelector(String selection) implements RuleApi.Selector {
        public List<String> select(List<String> candidates, long seed) {
            if (this.selection.equals("all")) return List.copyOf(candidates);
            int count = this.selection.equals("pair") ? 2 : 1;
            if (candidates.size() < count) return List.of();
            List<String> remaining = new ArrayList<>(candidates), selected = new ArrayList<>();
            SplittableRandom random = new SplittableRandom(seed);
            for (int i = 0; i < count; i++) selected.add(remaining.remove(random.nextInt(remaining.size())));
            return List.copyOf(selected);
        }
    }

    private static Rules from(Turn.Context context) {
        Program plan = context.turn().plan;
        HolderLookup.Provider lookup = context.turn().player == null
                ? HolderLookup.Provider.create(java.util.stream.Stream.empty()) : context.turn().player.registryAccess();
        return new Rules(context.prefix(), plan.defaults(), lookup, plan.history(), plan.calendar());
    }

    private static <T> MapCodec<BoundCondition<T>> conditionType(Codec<T> operands, ConditionCompiler<T> compiler) {
        return conditionType(operands, compiler, (value, catalog, kind, selection) -> {});
    }

    private static <T> MapCodec<BoundCondition<T>> conditionType(Codec<T> operands, ConditionCompiler<T> compiler,
                                                               ConditionScope<T> scope) {
        return operands.fieldOf("value").xmap(value -> new BoundCondition<>(value, compiler, List.of(), false, scope), BoundCondition::value);
    }

    private static <T> MapCodec<BoundEffect<T>> effectType(Codec<T> operands, EffectCompiler<T> compiler) {
        return operands.fieldOf("value").xmap(value -> new BoundEffect<>(value, compiler, List.of(), false), BoundEffect::value);
    }

    private static MapCodec<BoundCondition<List<JsonObject>>> groupType(boolean all) {
        return RuleApi.NODE_CODEC.listOf().fieldOf("value").xmap(value -> new BoundCondition<>(value,
                (rules, children, depth) -> {
                    List<Predicate<Turn>> compiled = children.stream().map(child -> rules.condition(child, depth + 1)).toList();
                    return turn -> {
                        for (Predicate<Turn> child : compiled) {
                            turn.step();
                            if (child.test(turn) != all) return !all;
                        }
                        return all;
                    };
                }, value, false, (children, catalog, kind, selection) -> {}), BoundCondition::value);
    }

    private static MapCodec<BoundCondition<JsonObject>> notType() {
        return RuleApi.NODE_CODEC.fieldOf("value").xmap(value -> new BoundCondition<>(value,
                (rules, child, depth) -> rules.condition(child, depth + 1).negate(), List.of(value), true, (child, catalog, kind, selection) -> {}), BoundCondition::value);
    }

    private static Codec<List<JsonElement>> tuple(int size) {
        return ExtraCodecs.JSON.listOf().validate(values -> values.size() == size
                ? DataResult.success(values) : DataResult.error(() -> "Expected " + size + " arguments: " + values));
    }

    public static void register(RegisterEvent event) {
        event.register(CausalityResourceKeys.SELECTOR_TYPE, entries -> List.of("one", "pair", "all").forEach(name ->
                entries.register(Causality.id(name), MapCodec.unit(new BuiltinSelector(name)))));
        event.register(CausalityResourceKeys.CONDITION_TYPE, entries -> {
            entries.register(Causality.id("capacity"), conditionType(Codec.STRING, (rules, value, depth) -> rules.conditionCapacity(value, depth),
                    (value, catalog, kind, selection) -> catalog.type(Identifier.parse(value).toString())));
            entries.register(Causality.id("theme"), conditionType(Codec.STRING, (rules, value, depth) -> rules.conditionTheme(value, depth)));
            entries.register(Causality.id("zone"), conditionType(Codec.STRING, (rules, value, depth) -> rules.conditionZone(value, depth)));
            entries.register(Causality.id("relation"), conditionType(Codec.STRING, (rules, value, depth) -> rules.conditionRelation(value, depth),
                    (value, catalog, kind, selection) -> {
                        if (!selection.equals("pair")) throw new IllegalArgumentException("relation requires pair");
                    }));
            entries.register(Causality.id("stat"), conditionType(tuple(3), (rules, value, depth) -> rules.conditionStat(value, depth),
                    (value, catalog, kind, selection) -> {
                        ObjectCatalog.Type type = catalog.types().get(kind);
                        if (type == null) throw new IllegalArgumentException("stat requires object scope");
                        ObjectCatalog.stat(type, text(value.get(0)));
                    }));
            entries.register(Causality.id("era"), conditionType(Codec.STRING, (rules, value, depth) -> rules.conditionEra(value, depth)));
            entries.register(Causality.id("all"), groupType(true));
            entries.register(Causality.id("any"), groupType(false));
            entries.register(Causality.id("not"), notType());
            entries.register(Causality.id("fact"), conditionType(tuple(2), (rules, value, depth) -> rules.conditionFact(value, depth)));
            entries.register(Causality.id("ne"), conditionType(tuple(2), (rules, value, depth) -> rules.conditionNe(value, depth)));
            entries.register(Causality.id("lt"), conditionType(tuple(2), (rules, value, depth) -> rules.conditionLt(value, depth)));
            entries.register(Causality.id("le"), conditionType(tuple(2), (rules, value, depth) -> rules.conditionLe(value, depth)));
            entries.register(Causality.id("gt"), conditionType(tuple(2), (rules, value, depth) -> rules.conditionGt(value, depth)));
            entries.register(Causality.id("ge"), conditionType(tuple(2), (rules, value, depth) -> rules.conditionGe(value, depth)));
            entries.register(Causality.id("member"), conditionType(Codec.STRING, (rules, value, depth) -> rules.conditionMember(value, depth)));
            entries.register(Causality.id("winner"), conditionType(Codec.STRING, (rules, value, depth) -> rules.conditionWinner(value, depth)));
            entries.register(Causality.id("claimed"), conditionType(Codec.STRING, (rules, value, depth) -> rules.conditionClaimed(value, depth)));
            entries.register(Causality.id("online"), conditionType(Codec.BOOL, (rules, value, depth) -> rules.conditionOnline(value, depth)));
            entries.register(Causality.id("saturn"), conditionType(DataCodecs.OBJECT, (rules, value, depth) -> rules.conditionSaturn(value, depth)));
        });
        event.register(CausalityResourceKeys.EFFECT_TYPE, entries -> {
            entries.register(Causality.id("set"), effectType(tuple(2), (rules, value, catalog, kind, selection) -> rules.effectSet(value, catalog, kind, selection)));
            entries.register(Causality.id("add"), effectType(tuple(2), (rules, value, catalog, kind, selection) -> rules.effectAdd(value, catalog, kind, selection)));
            entries.register(Causality.id("join"), effectType(Codec.STRING, (rules, value, catalog, kind, selection) -> rules.effectJoin(value, catalog, kind, selection)));
            entries.register(Causality.id("withdraw"), effectType(Codec.STRING, (rules, value, catalog, kind, selection) -> rules.effectWithdraw(value, catalog, kind, selection)));
            entries.register(Causality.id("claim"), effectType(Codec.STRING, (rules, value, catalog, kind, selection) -> rules.effectClaim(value, catalog, kind, selection)));
            entries.register(Causality.id("standings"), effectType(tuple(3), (rules, value, catalog, kind, selection) -> rules.effectStandings(value, catalog, kind, selection)));
            entries.register(Causality.id("attendance"), effectType(tuple(2), (rules, value, catalog, kind, selection) -> rules.effectAttendance(value, catalog, kind, selection)));
            entries.register(Causality.id("change_era"), effectType(Codec.STRING, (rules, value, catalog, kind, selection) -> rules.effectChangeEra(value, catalog, kind, selection)));
            entries.register(Causality.id("chronicle"), effectType(ExtraCodecs.JSON, (rules, value, catalog, kind, selection) -> rules.effectChronicle(value, catalog, kind, selection)));
            entries.register(Causality.id("add_fact"), effectType(tuple(2), (rules, value, catalog, kind, selection) -> rules.effectAddFact(value, catalog, kind, selection)));
            entries.register(Causality.id("emit"), Codec.STRING.fieldOf("value").xmap(value -> new BoundEffect<>(value, (rules, operand, catalog, kind, selection) -> rules.effectEmit(operand, catalog, kind, selection), List.of(new SignalReference(".value", value)), false), BoundEffect::value));
            entries.register(Causality.id("schedule"), tuple(3).fieldOf("value").xmap(value -> new BoundEffect<>(value, (rules, operand, catalog, kind, selection) -> rules.effectSchedule(operand, catalog, kind, selection), List.of(new SignalReference(".value[2]", signal(value.get(2)))), false), BoundEffect::value));
            entries.register(Causality.id("cancel"), effectType(Codec.STRING, (rules, value, catalog, kind, selection) -> rules.effectCancel(value, catalog, kind, selection)));
            entries.register(Causality.id("roll"), effectType(tuple(4), (rules, value, catalog, kind, selection) -> rules.effectRoll(value, catalog, kind, selection)));
            entries.register(Causality.id("rank"), effectType(tuple(2), (rules, value, catalog, kind, selection) -> rules.effectRank(value, catalog, kind, selection)));
            entries.register(Causality.id("saturn"), effectType(DataCodecs.OBJECT, (rules, value, catalog, kind, selection) -> rules.effectSaturn(value, catalog, kind, selection)));
            entries.register(Causality.id("deposit"), effectType(tuple(2), (rules, value, catalog, kind, selection) -> rules.effectDeposit(value, catalog, kind, selection)));
            entries.register(Causality.id("refund"), effectType(Codec.STRING, (rules, value, catalog, kind, selection) -> rules.effectRefund(value, catalog, kind, selection)));
            entries.register(Causality.id("refund_all"), effectType(Codec.STRING, (rules, value, catalog, kind, selection) -> rules.effectRefundAll(value, catalog, kind, selection)));
            entries.register(Causality.id("collect"), effectType(Codec.STRING, (rules, value, catalog, kind, selection) -> rules.effectCollect(value, catalog, kind, selection)));
            entries.register(Causality.id("cost"), effectType(DataCodecs.OBJECT, (rules, value, catalog, kind, selection) -> rules.effectCost(value, catalog, kind, selection)));
            entries.register(Causality.id("spawn"), effectType(tuple(2), (rules, value, catalog, kind, selection) -> rules.effectSpawn(value, catalog, kind, selection)));
            entries.register(Causality.id("event_name"), effectType(ObjectCatalog.Title.CODEC, (rules, value, catalog, kind, selection) -> rules.effectEventName(value, catalog, kind, selection)));
            entries.register(Causality.id("stat_add"), effectType(tuple(2), (rules, value, catalog, kind, selection) -> rules.effectStatAdd(value, catalog, kind, selection)));
            entries.register(Causality.id("stat_set"), effectType(tuple(2), (rules, value, catalog, kind, selection) -> rules.effectStatSet(value, catalog, kind, selection)));
            entries.register(Causality.id("target_add"), effectType(tuple(2), (rules, value, catalog, kind, selection) -> rules.effectTargetAdd(value, catalog, kind, selection)));
            entries.register(Causality.id("relate"), effectType(Codec.STRING, (rules, value, catalog, kind, selection) -> rules.effectRelate(value, catalog, kind, selection)));
            entries.register(Causality.id("succeed_sect"), Codec.STRING.fieldOf("value").xmap(value -> new BoundEffect<>(value, (rules, operand, catalog, kind, selection) -> rules.effectSucceedSect(operand, catalog, kind, selection), List.of(), true), BoundEffect::value));
            entries.register(Causality.id("retire"), effectType(Codec.STRING, (rules, value, catalog, kind, selection) -> rules.effectRetire(value, catalog, kind, selection)));
        });
    }
    String key(JsonElement e) {
        String k = this.prefix + local(text(e));
        if (!this.defaults.containsKey(k)) throw new IllegalArgumentException("Unknown fact " + k);
        return k;
    }

    private String number(JsonElement e) {
        String k = this.key(e);
        if (!(this.defaults.get(k) instanceof Integer))
            throw new IllegalArgumentException("Not integer: " + k);
        return k;
    }

    private Object typed(String k, JsonElement e) {
        Object value = scalar(e);
        if (!this.defaults.get(k).getClass().isInstance(value))
            throw new IllegalArgumentException("Type mismatch: " + k);
        return value;
    }

    <T> T decode(Registry<?> types, Codec<T> codec, JsonElement e) {
        Identifier type = Identifier.parse(text(e.getAsJsonObject().get("type")));
        if (!types.containsKey(type))
            throw new IllegalArgumentException("Unknown Saturn type " + type);
        return codec.parse(this.lookup.createSerializationContext(JsonOps.INSTANCE), e).getOrThrow();
    }

    <T> T extension(Registry<MapCodec<? extends T>> registry, JsonElement node) {
        Identifier id = Identifier.parse(text(node.getAsJsonObject().get("type")));
        var codec = registry.get(id).orElseThrow(() -> new IllegalArgumentException("Unknown operation " + id)).value();
        return codec.codec().parse(this.lookup.createSerializationContext(JsonOps.INSTANCE), node).getOrThrow(IllegalArgumentException::new);
    }

    private String roster(JsonElement e) {
        String k = this.key(e);
        if (!"".equals(this.defaults.get(k)))
            throw new IllegalArgumentException("Roster must start empty: " + k);
        return k;
    }

    Predicate<Turn> condition(JsonElement node, int depth) {
        if (depth > 32) throw new IllegalArgumentException("Condition too deep");
        RuleApi.Condition decoded = this.extension(CausalityRegistries.CONDITION_TYPE, node);
        if (decoded instanceof BoundCondition<?> bound) return bound.compile(this, depth);
        return turn -> decoded.test(new Turn.ReadView(turn.context(this.prefix)));
    }

    void validateCondition(JsonElement node, ObjectCatalog catalog, String kind, String selection, int depth) {
        if (depth > 32) throw new IllegalArgumentException("Condition too deep");
        RuleApi.Condition decoded = this.extension(CausalityRegistries.CONDITION_TYPE, node);
        if (decoded instanceof BoundCondition<?> bound) this.validateBound(bound, catalog, kind, selection, depth);
    }

    private <T> void validateBound(BoundCondition<T> bound, ObjectCatalog catalog, String kind, String selection, int depth) {
        bound.scope().validate(bound.value(), catalog, kind, selection);
        for (JsonObject child : bound.children()) this.validateCondition(child, catalog, kind, selection, depth + 1);
    }

    Consumer<Turn> effect(JsonElement node, ObjectCatalog catalog, String kind, String selection) {
        RuleApi.Effect decoded = this.extension(CausalityRegistries.EFFECT_TYPE, node);
        if (decoded instanceof BoundEffect<?> bound) return bound.compile(this, catalog, kind, selection);
        return turn -> decoded.apply(turn.context(this.prefix));
    }

    private Predicate<Turn> conditionCapacity(String v, int depth) {
        String id = Identifier.parse(v).toString();
        return t -> t.objects.capacity(t.plan.catalog().type(id));
    }

    private Predicate<Turn> conditionTheme(String v, int depth) {
        String expected = v;
        return t -> {
            Geography geo = t.origin.geography();
            return geo != null && expected.equals(geo.theme());
        };
    }

    private Predicate<Turn> conditionZone(String v, int depth) {
        String expected = v;
        return t -> {
            Geography geo = t.origin.geography();
            return geo != null && expected.equals(geo.zone());
        };
    }

    private Predicate<Turn> conditionRelation(String v, int depth) {
        String value = local(v);
        return t -> value.equals(t.objects.relation());
    }

    private Predicate<Turn> conditionStat(List<JsonElement> v, int depth) {
        List<JsonElement> a = v;
        String key = local(text(a.get(0))), cmp = text(a.get(1));
        int n = integer(a.get(2), Integer.MIN_VALUE, Integer.MAX_VALUE);
        java.util.function.IntPredicate compare = switch (cmp) {
            case "lt" -> x -> x < n;
            case "le" -> x -> x <= n;
            case "gt" -> x -> x > n;
            case "ge" -> x -> x >= n;
            case "eq" -> x -> x == n;
            case "ne" -> x -> x != n;
            default -> throw new IllegalArgumentException("Unknown stat comparison");
        };
        return t -> compare.test(t.objects.stat(key));
    }

    private Predicate<Turn> conditionEra(String v, int depth) {
        String id = local(v);
        if (this.calendar.reform().isEmpty() && this.calendar.eras().stream().noneMatch(era -> era.id().equals(id)))
            throw new IllegalArgumentException("Unknown era " + id);
        return t -> {
            WorldCalendar.Date date = t.date();
            t.note("era=" + (date.era() == null ? "-" : date.era().id()));
            return date.era() != null && id.equals(date.era().id());
        };
    }

    private Predicate<Turn> conditionFact(List<JsonElement> v, int depth) {
        List<JsonElement> a = v;
        String k = this.key(a.get(0));
        Object value = this.typed(k, a.get(1));
        return t -> value.equals(t.read(k));
    }

    private Predicate<Turn> conditionNe(List<JsonElement> v, int depth) {
        List<JsonElement> a = v;
        String k = this.key(a.get(0));
        Object value = this.typed(k, a.get(1));
        return t -> !value.equals(t.read(k));
    }

    private Predicate<Turn> conditionLt(List<JsonElement> v, int depth) {
        List<JsonElement> a = v;
        String k = this.number(a.get(0));
        int n = (int) this.typed(k, a.get(1));
        return t -> {
            int x = (int) t.read(k);
            return x < n;
        };
    }

    private Predicate<Turn> conditionLe(List<JsonElement> v, int depth) {
        List<JsonElement> a = v;
        String k = this.number(a.get(0));
        int n = (int) this.typed(k, a.get(1));
        return t -> {
            int x = (int) t.read(k);
            return x <= n;
        };
    }

    private Predicate<Turn> conditionGt(List<JsonElement> v, int depth) {
        List<JsonElement> a = v;
        String k = this.number(a.get(0));
        int n = (int) this.typed(k, a.get(1));
        return t -> {
            int x = (int) t.read(k);
            return x > n;
        };
    }

    private Predicate<Turn> conditionGe(List<JsonElement> v, int depth) {
        List<JsonElement> a = v;
        String k = this.number(a.get(0));
        int n = (int) this.typed(k, a.get(1));
        return t -> {
            int x = (int) t.read(k);
            return x >= n;
        };
    }

    private Predicate<Turn> conditionMember(String v, int depth) {
        String k = this.roster(new JsonPrimitive(v));
        return t -> t.origin.actor() != null && t.roster(k).test(t.origin.actor(), "member");
    }

    private Predicate<Turn> conditionWinner(String v, int depth) {
        String k = this.roster(new JsonPrimitive(v));
        return t -> t.origin.actor() != null && t.roster(k).test(t.origin.actor(), "winner");
    }

    private Predicate<Turn> conditionClaimed(String v, int depth) {
        String k = this.roster(new JsonPrimitive(v));
        return t -> t.origin.actor() != null && t.roster(k).test(t.origin.actor(), "claimed");
    }

    private Predicate<Turn> conditionOnline(boolean v, int depth) {
        boolean expected = v;
        return t -> (t.player != null) == expected;
    }

    private Predicate<Turn> conditionSaturn(JsonObject v, int depth) {
        EntityCondition check = this.decode(SaturnRegistries.ENTITY_CONDITION_TYPE, EntityCondition.SINGLE_CODEC, v);
        return t -> t.player != null && check.test(t.player, t.formula("condition"));
    }

    private Consumer<Turn> effectSet(List<JsonElement> v, ObjectCatalog catalog, String kind, String selection) {
        List<JsonElement> a = v;
        String k = this.key(a.get(0));
        Object value = this.typed(k, a.get(1));
        return t -> t.write(k, value);
    }

    private Consumer<Turn> effectAdd(List<JsonElement> v, ObjectCatalog catalog, String kind, String selection) {
        List<JsonElement> a = v;
        String k = this.number(a.get(0));
        int value = (int) this.typed(k, a.get(1));
        return t -> t.write(k, Math.addExact((int) t.read(k), value));
    }

    private Consumer<Turn> effectJoin(String v, ObjectCatalog catalog, String kind, String selection) {
        String k = this.roster(new JsonPrimitive(v));
        return t -> t.write(k, t.roster(k).update(t.origin.actor(), "join"));
    }

    private Consumer<Turn> effectWithdraw(String v, ObjectCatalog catalog, String kind, String selection) {
        String k = this.roster(new JsonPrimitive(v));
        return t -> t.write(k, t.roster(k).update(t.origin.actor(), "withdraw"));
    }

    private Consumer<Turn> effectClaim(String v, ObjectCatalog catalog, String kind, String selection) {
        String k = this.roster(new JsonPrimitive(v));
        return t -> t.write(k, t.roster(k).update(t.origin.actor(), "claim"));
    }

    private Consumer<Turn> effectStandings(List<JsonElement> v, ObjectCatalog catalog, String kind, String selection) {
        List<JsonElement> a = v;
        String k = this.roster(a.get(0)), round = this.number(a.get(1));
        int bound = integer(a.get(2), 1, 1000000);
        return t -> t.write(k, t.roster(k).score(t, (int) t.read(round), bound));
    }

    private Consumer<Turn> effectAttendance(List<JsonElement> v, ObjectCatalog catalog, String kind, String selection) {
        List<JsonElement> a = v;
        String k = this.roster(a.get(0)), n = this.number(a.get(1));
        return t -> t.write(n, t.roster(k).size());
    }

    private Consumer<Turn> effectChangeEra(String v, ObjectCatalog catalog, String kind, String selection) {
        if (this.calendar.reform().isEmpty())
            throw new IllegalArgumentException("change_era requires calendar.reform");
        String id = local(v);
        return t -> t.renameEra(id);
    }

    private Consumer<Turn> effectChronicle(JsonElement v, ObjectCatalog catalog, String kind, String selection) {
        if (this.history == null)
            throw new IllegalArgumentException("chronicle requires history");
        Map<String, String> passages;
        if (v.isJsonObject()) {
            fields(v.getAsJsonObject(), "views");
            passages = this.history.views(v.getAsJsonObject());
        } else passages = Map.of(this.history.primary(), text(v));
        if (passages.isEmpty() || passages.values().stream().anyMatch(x -> x.isBlank() || x.length() > 240
                || x.split("\\{name}", -1).length > 5))
            throw new IllegalArgumentException("Invalid chronicle entry");
        return t -> t.publish(passages);
    }

    private Consumer<Turn> effectAddFact(List<JsonElement> v, ObjectCatalog catalog, String kind, String selection) {
        List<JsonElement> a = v;
        String dest = this.number(a.get(0)), src = this.number(a.get(1));
        return t -> t.write(dest, Math.addExact((int) t.read(dest), (int) t.read(src)));
    }

    private Consumer<Turn> effectEmit(String v, ObjectCatalog catalog, String kind, String selection) {
        String s = Identifier.parse(v).toString();
        return t -> t.emit(s);
    }

    private Consumer<Turn> effectSchedule(List<JsonElement> v, ObjectCatalog catalog, String kind, String selection) {
        List<JsonElement> a = v;
        String name = this.prefix + local(text(a.get(0)));
        var delay = this.calendar.interval(a.get(1));
        String s = signal(a.get(2));
        return t -> t.timer(name, delay.delay(t.time), s);
    }

    private Consumer<Turn> effectCancel(String v, ObjectCatalog catalog, String kind, String selection) {
        String k = this.prefix + local(v);
        return t -> t.timer(k, 0, null);
    }

    private Consumer<Turn> effectRoll(List<JsonElement> v, ObjectCatalog catalog, String kind, String selection) {
        List<JsonElement> a = v;
        String k = this.number(a.get(0)), slot = local(text(a.get(1))), round = this.number(a.get(2));
        int bound = integer(a.get(3), 1, Integer.MAX_VALUE);
        return t -> t.write(k, t.roll(slot + "/" + t.read(round), bound));
    }

    private Consumer<Turn> effectRank(List<JsonElement> v, ObjectCatalog catalog, String kind, String selection) {
        List<JsonElement> a = v;
        String k = this.key(a.get(0));
        this.typed(k, new JsonPrimitive(""));
        List<String> scores = a.get(1).getAsJsonArray().asList().stream().map(this::number).toList();
        if (scores.isEmpty() || new HashSet<>(scores).size() != scores.size())
            throw new IllegalArgumentException("Invalid roster");
        return t -> {
            Map<String, Integer> points = new TreeMap<>();
            for (String s : scores)
                points.put(s.substring(this.prefix.length()), (int) t.read(s));
            String order = String.join(",", points.keySet().stream().sorted(Comparator.<String>comparingInt(points::get)
                    .reversed().thenComparing(String::compareTo)).toList());
            if (order.length() > 512) throw new IllegalStateException("Ranking too large");
            t.write(k, order);
        };
    }

    private Consumer<Turn> effectSaturn(JsonObject v, ObjectCatalog catalog, String kind, String selection) {
        EntityAction action = this.decode(SaturnRegistries.ENTITY_ACTION_TYPE, EntityAction.SINGLE_CODEC, v);
        return t -> t.action(action);
    }

    private Consumer<Turn> effectDeposit(List<JsonElement> v, ObjectCatalog catalog, String kind, String selection) {
        List<JsonElement> a = v;
        String k = this.prefix + local(text(a.get(0)));
        int amount = integer(a.get(1), 1, 64);
        return t -> t.payment("deposit", k, amount);
    }

    private Consumer<Turn> effectRefund(String v, ObjectCatalog catalog, String kind, String selection) {
        String k = this.prefix + local(v);
        return t -> t.payment("refund", k, 0);
    }

    private Consumer<Turn> effectRefundAll(String v, ObjectCatalog catalog, String kind, String selection) {
        String k = this.prefix + local(v);
        return t -> t.payment("refund_all", k, 0);
    }

    private Consumer<Turn> effectCollect(String v, ObjectCatalog catalog, String kind, String selection) {
        String k = this.prefix + local(v);
        return t -> t.payment("collect", k, 0);
    }

    private Consumer<Turn> effectCost(JsonObject v, ObjectCatalog catalog, String kind, String selection) {
        require(v.getAsJsonObject(), "type", "saturn:resource");
        Cost cost = this.decode(SaturnRegistries.COST_TYPE, Cost.TYPED_CODEC, v);
        return t -> t.costs.add(cost);
    }

    private Consumer<Turn> effectSpawn(List<JsonElement> v, ObjectCatalog catalog, String kind, String selection) {
        List<JsonElement> a = v;
        if (a.size() != 2) throw new IllegalArgumentException("spawn: [type,count]");
        ObjectCatalog.Type type = catalog.type(signal(a.get(0)));
        int count = integer(a.get(1), 1, 256);
        return t -> {
            for (int i = 0; i < count; i++) {
                t.step();
                t.objects.spawn(type);
            }
        };
    }

    private Consumer<Turn> effectEventName(ObjectCatalog.Title v, ObjectCatalog catalog, String kind, String selection) {
        ObjectCatalog.Title title = v;
        Identifier id = title.pool();
        CompiledNamePool pool = catalog.pools().get(id);
        if (pool == null) throw new IllegalArgumentException("Unknown name pool: " + id);
        return t -> t.objects.title(pool, title);
    }

    private Consumer<Turn> effectStatAdd(List<JsonElement> v, ObjectCatalog catalog, String kind, String selection) {
        List<JsonElement> a = v;
        if (a.size() != 2) throw new IllegalArgumentException("Expected [stat,amount]");
        String key = ObjectCatalog.stat(catalog.type(kind), text(a.get(0)));
        int n = integer(a.get(1), Integer.MIN_VALUE, Integer.MAX_VALUE);
        return t -> t.objects.write(key, n, "stat_add");
    }

    private Consumer<Turn> effectStatSet(List<JsonElement> v, ObjectCatalog catalog, String kind, String selection) {
        List<JsonElement> a = v;
        if (a.size() != 2) throw new IllegalArgumentException("Expected [stat,amount]");
        String key = ObjectCatalog.stat(catalog.type(kind), text(a.get(0)));
        int n = integer(a.get(1), Integer.MIN_VALUE, Integer.MAX_VALUE);
        return t -> t.objects.write(key, n, "stat_set");
    }

    private Consumer<Turn> effectTargetAdd(List<JsonElement> v, ObjectCatalog catalog, String kind, String selection) {
        List<JsonElement> a = v;
        if (a.size() != 2) throw new IllegalArgumentException("Expected [stat,amount]");
        String key = ObjectCatalog.stat(catalog.type(kind), text(a.get(0)));
        int n = integer(a.get(1), Integer.MIN_VALUE, Integer.MAX_VALUE);
        if (!selection.equals("pair"))
            throw new IllegalArgumentException("target_add requires pair");
        return t -> t.objects.write(key, n, "target_add");
    }

    private Consumer<Turn> effectRelate(String v, ObjectCatalog catalog, String kind, String selection) {
        if (!selection.equals("pair"))
            throw new IllegalArgumentException("relate requires pair");
        String relation = local(v);
        return t -> t.objects.relate(relation);
    }

    private Consumer<Turn> effectSucceedSect(String v, ObjectCatalog catalog, String kind, String selection) {
        ObjectCatalog.Type type = catalog.type(kind);
        if (!v.equals("self"))
            throw new IllegalArgumentException("succeed_sect requires self");
        return t -> t.objects.succeed(type);
    }

    private Consumer<Turn> effectRetire(String v, ObjectCatalog catalog, String kind, String selection) {
        catalog.type(kind);
        String who = v;
        if (!who.equals("self") && !(who.equals("target") && selection.equals("pair")))
            throw new IllegalArgumentException("Invalid retirement target");
        return t -> t.objects.retire(who.equals("target"));
    }
}
