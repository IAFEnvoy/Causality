package com.iafenvoy.causality.data.event.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public record RollEffect(String fact, String slot, String round, int bound) implements BuiltinEffect {
    public static final MapCodec<RollEffect> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("fact").forGetter(RollEffect::fact),
            Codec.STRING.fieldOf("slot").forGetter(RollEffect::slot),
            Codec.STRING.fieldOf("round").forGetter(RollEffect::round),
            Codec.intRange(1, Integer.MAX_VALUE).fieldOf("bound").forGetter(RollEffect::bound)
    ).apply(i, RollEffect::new));

    @Override
    public MapCodec<RollEffect> codec() {
        return CODEC;
    }
}
