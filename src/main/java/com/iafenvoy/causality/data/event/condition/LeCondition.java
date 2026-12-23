package com.iafenvoy.causality.data.event.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public record LeCondition(String fact, int amount) implements BuiltinCondition {
    public static final MapCodec<LeCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("fact").forGetter(LeCondition::fact),
            Codec.INT.fieldOf("amount").forGetter(LeCondition::amount)
    ).apply(i, LeCondition::new));

    @Override
    public MapCodec<LeCondition> codec() { return CODEC; }
}
