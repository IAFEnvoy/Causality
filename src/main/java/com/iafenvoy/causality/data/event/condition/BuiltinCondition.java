package com.iafenvoy.causality.data.event.condition;

import com.iafenvoy.causality.api.RuleApi;

import java.util.List;

public sealed interface BuiltinCondition extends RuleApi.Condition permits
        AllCondition, AnyCondition, CapacityCondition, ClaimedCondition, EraCondition, FactCondition,
        GeCondition, GtCondition, LeCondition, LinkedCondition, LtCondition, MemberCondition,
        NeCondition, NotCondition, OnlineCondition, RelationCondition, SaturnCondition, StageCondition,
        StatCondition, ThemeCondition, WinnerCondition, ZoneCondition {
    default List<RuleApi.Condition> children() { return List.of(); }

    @Override
    default boolean test(RuleApi.Read context) {
        return ((Evaluator) context).evaluate(this);
    }

    interface Evaluator extends RuleApi.Read {
        boolean evaluate(BuiltinCondition condition);
    }
}
