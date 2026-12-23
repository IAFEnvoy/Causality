package com.iafenvoy.causality.data.event.condition;

import com.iafenvoy.causality.api.RuleApi;
import com.mojang.serialization.MapCodec;

import java.util.List;

public record AllCondition(List<RuleApi.Condition> value) implements BuiltinCondition {
    public static final MapCodec<AllCondition> CODEC = RuleApi.Condition.CODEC.listOf().fieldOf("value").xmap(AllCondition::new, AllCondition::value);

    @Override
    public MapCodec<AllCondition> codec() { return CODEC; }

    @Override
    public List<RuleApi.Condition> children() { return this.value; }
}
