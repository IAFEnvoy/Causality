package com.iafenvoy.causality.data.event.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

public record EraCondition(String value) implements BuiltinCondition {
    public static final MapCodec<EraCondition> CODEC = Codec.STRING.fieldOf("value").xmap(EraCondition::new, EraCondition::value);

    @Override
    public MapCodec<EraCondition> codec() { return CODEC; }
}
