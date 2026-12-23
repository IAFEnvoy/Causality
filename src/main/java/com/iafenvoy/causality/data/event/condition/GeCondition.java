package com.iafenvoy.causality.data.event.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public record GeCondition(String fact, int amount) implements BuiltinCondition {
    public static final MapCodec<GeCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("fact").forGetter(GeCondition::fact),
            Codec.INT.fieldOf("amount").forGetter(GeCondition::amount)
    ).apply(i, GeCondition::new));

    @Override
    public MapCodec<GeCondition> codec() { return CODEC; }
}
