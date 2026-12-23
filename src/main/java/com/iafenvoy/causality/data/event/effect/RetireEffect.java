package com.iafenvoy.causality.data.event.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

public record RetireEffect(String value) implements BuiltinEffect {
    public static final MapCodec<RetireEffect> CODEC = Codec.STRING.fieldOf("value").xmap(RetireEffect::new, RetireEffect::value);

    @Override
    public MapCodec<RetireEffect> codec() {
        return CODEC;
    }
}
