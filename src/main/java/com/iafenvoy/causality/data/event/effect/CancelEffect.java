package com.iafenvoy.causality.data.event.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

public record CancelEffect(String value) implements BuiltinEffect {
    public static final MapCodec<CancelEffect> CODEC = Codec.STRING.fieldOf("value").xmap(CancelEffect::new, CancelEffect::value);

    @Override
    public MapCodec<CancelEffect> codec() { return CODEC; }
}
