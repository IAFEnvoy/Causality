package com.iafenvoy.causality.data.event.effect;

import com.iafenvoy.causality.data.event.FactValue;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public record SetEffect(String fact, FactValue value) implements BuiltinEffect {
    public static final MapCodec<SetEffect> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("fact").forGetter(SetEffect::fact),
            FactValue.CODEC.fieldOf("value").forGetter(SetEffect::value)
    ).apply(i, SetEffect::new));

    @Override
    public MapCodec<SetEffect> codec() { return CODEC; }
}
