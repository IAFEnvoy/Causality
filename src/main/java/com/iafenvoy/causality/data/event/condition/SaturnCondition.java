package com.iafenvoy.causality.data.event.condition;

import com.iafenvoy.saturn.data.condition.EntityCondition;
import com.mojang.serialization.MapCodec;

public record SaturnCondition(EntityCondition value) implements BuiltinCondition {
    public static final MapCodec<SaturnCondition> CODEC = EntityCondition.SINGLE_CODEC.fieldOf("value").xmap(SaturnCondition::new, SaturnCondition::value);

    @Override
    public MapCodec<SaturnCondition> codec() {
        return CODEC;
    }
}
