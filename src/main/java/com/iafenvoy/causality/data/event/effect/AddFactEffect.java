package com.iafenvoy.causality.data.event.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public record AddFactEffect(String fact, String source) implements BuiltinEffect {
    public static final MapCodec<AddFactEffect> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("fact").forGetter(AddFactEffect::fact),
            Codec.STRING.fieldOf("source").forGetter(AddFactEffect::source)
    ).apply(i, AddFactEffect::new));

    @Override
    public MapCodec<AddFactEffect> codec() { return CODEC; }
}
