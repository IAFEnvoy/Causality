package com.iafenvoy.causality.data.event.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public record AddEffect(String fact, int amount) implements BuiltinEffect {
    public static final MapCodec<AddEffect> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("fact").forGetter(AddEffect::fact),
            Codec.INT.fieldOf("amount").forGetter(AddEffect::amount)
    ).apply(i, AddEffect::new));

    @Override
    public MapCodec<AddEffect> codec() { return CODEC; }
}
