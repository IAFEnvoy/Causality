package com.iafenvoy.causality.data.event.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public record LtCondition(String fact, int amount) implements BuiltinCondition {
    public static final MapCodec<LtCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("fact").forGetter(LtCondition::fact),
            Codec.INT.fieldOf("amount").forGetter(LtCondition::amount)
    ).apply(i, LtCondition::new));

    @Override
    public MapCodec<LtCondition> codec() { return CODEC; }
}
