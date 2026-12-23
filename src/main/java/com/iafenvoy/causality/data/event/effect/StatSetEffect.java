package com.iafenvoy.causality.data.event.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public record StatSetEffect(String stat, int amount) implements BuiltinEffect {
    public static final MapCodec<StatSetEffect> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("stat").forGetter(StatSetEffect::stat),
            Codec.INT.fieldOf("amount").forGetter(StatSetEffect::amount)
    ).apply(i, StatSetEffect::new));

    @Override
    public MapCodec<StatSetEffect> codec() { return CODEC; }
}
