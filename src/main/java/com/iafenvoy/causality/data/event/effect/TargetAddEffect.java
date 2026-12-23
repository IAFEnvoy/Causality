package com.iafenvoy.causality.data.event.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public record TargetAddEffect(String stat, int amount) implements BuiltinEffect {
    public static final MapCodec<TargetAddEffect> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("stat").forGetter(TargetAddEffect::stat),
            Codec.INT.fieldOf("amount").forGetter(TargetAddEffect::amount)
    ).apply(i, TargetAddEffect::new));

    @Override
    public MapCodec<TargetAddEffect> codec() { return CODEC; }
}
