package com.iafenvoy.causality.data.event.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

public record CollectEffect(String value) implements BuiltinEffect {
    public static final MapCodec<CollectEffect> CODEC = Codec.STRING.fieldOf("value").xmap(CollectEffect::new, CollectEffect::value);

    @Override
    public MapCodec<CollectEffect> codec() { return CODEC; }
}
