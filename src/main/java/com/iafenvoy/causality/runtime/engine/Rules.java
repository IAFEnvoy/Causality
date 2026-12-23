package com.iafenvoy.causality.runtime.engine;

import com.iafenvoy.causality.api.RuleApi;
import com.iafenvoy.causality.data.calendar.WorldCalendar;
import com.iafenvoy.causality.data.event.FactValue;
import com.iafenvoy.causality.data.event.condition.BuiltinCondition;
import com.iafenvoy.causality.data.event.effect.BuiltinEffect;
import com.iafenvoy.causality.data.history.Almanac;

import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static com.iafenvoy.causality.data.DefinitionFields.local;

record Rules(String prefix, Map<String, Object> defaults, Almanac history, WorldCalendar calendar) {
    static Rules from(Turn.Context context) {
        Program plan = context.turn().plan;
        return new Rules(context.prefix(), plan.defaults(), plan.history(), plan.calendar());
    }

    String key(String localKey) {
        String key = this.prefix + local(localKey);
        if (!this.defaults.containsKey(key)) throw new IllegalArgumentException("Unknown fact " + key);
        return key;
    }

    String number(String localKey) {
        String key = this.key(localKey);
        if (!(this.defaults.get(key) instanceof Integer)) throw new IllegalArgumentException("Not integer: " + key);
        return key;
    }

    Object typed(String key, FactValue fact) {
        Object value = fact.raw();
        if (!this.defaults.get(key).getClass().isInstance(value)) throw new IllegalArgumentException("Type mismatch: " + key);
        return value;
    }

    String roster(String localKey) {
        String key = this.key(localKey);
        if (!"".equals(this.defaults.get(key))) throw new IllegalArgumentException("Roster must start empty: " + key);
        return key;
    }

    Predicate<Turn> condition(RuleApi.Condition node, int depth) {
        if (depth > 32) throw new IllegalArgumentException("Condition too deep");
        if (node instanceof BuiltinCondition builtin) return ConditionCompiler.compile(builtin, this, depth);
        return turn -> node.test(new Turn.ReadView(new Turn.Context(turn, this.prefix, "", "")));
    }

    Consumer<Turn> effect(RuleApi.Effect node, ObjectCatalog catalog, String kind, String selection) {
        if (node instanceof BuiltinEffect builtin) return EffectCompiler.compile(builtin, this, catalog, kind, selection);
        return turn -> node.apply(new Turn.Context(turn, this.prefix, kind, selection));
    }
}
