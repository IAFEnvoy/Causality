package com.iafenvoy.causality.data.event.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

public record RelateEffect(String value) implements BuiltinEffect {
    public static final MapCodec<RelateEffect> CODEC = Codec.STRING.fieldOf("value").xmap(RelateEffect::new, RelateEffect::value);

    @Override
    public MapCodec<RelateEffect> codec() { return CODEC; }
}
