package com.iafenvoy.causality.data.event.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

public record ChangeEraEffect(String value) implements BuiltinEffect {
    public static final MapCodec<ChangeEraEffect> CODEC = Codec.STRING.fieldOf("value").xmap(ChangeEraEffect::new, ChangeEraEffect::value);

    @Override
    public MapCodec<ChangeEraEffect> codec() {
        return CODEC;
    }
}
