package com.iafenvoy.causality.data.event.condition;

import com.iafenvoy.causality.api.RuleApi;
import com.mojang.serialization.MapCodec;

import java.util.List;

public record AnyCondition(List<RuleApi.Condition> value) implements BuiltinCondition {
    public static final MapCodec<AnyCondition> CODEC = RuleApi.Condition.CODEC.listOf().fieldOf("value").xmap(AnyCondition::new, AnyCondition::value);

    @Override
    public MapCodec<AnyCondition> codec() {
        return CODEC;
    }

    @Override
    public List<RuleApi.Condition> children() {
        return this.value;
    }
}
