package com.iafenvoy.causality.data.event.condition;

import com.iafenvoy.causality.api.RuleApi;
import com.mojang.serialization.MapCodec;

import java.util.List;

public record NotCondition(RuleApi.Condition value) implements BuiltinCondition {
    public static final MapCodec<NotCondition> CODEC = RuleApi.Condition.CODEC.fieldOf("value").xmap(NotCondition::new, NotCondition::value);

    @Override
    public MapCodec<NotCondition> codec() { return CODEC; }

    @Override
    public List<RuleApi.Condition> children() { return List.of(this.value); }
}
