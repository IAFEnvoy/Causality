package com.iafenvoy.causality.data.event.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public record StatAddEffect(String stat, int amount) implements BuiltinEffect {
    public static final MapCodec<StatAddEffect> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("stat").forGetter(StatAddEffect::stat),
            Codec.INT.fieldOf("amount").forGetter(StatAddEffect::amount)
    ).apply(i, StatAddEffect::new));

    @Override
    public MapCodec<StatAddEffect> codec() { return CODEC; }
}
