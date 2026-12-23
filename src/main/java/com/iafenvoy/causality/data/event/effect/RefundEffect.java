package com.iafenvoy.causality.data.event.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

public record RefundEffect(String value) implements BuiltinEffect {
    public static final MapCodec<RefundEffect> CODEC = Codec.STRING.fieldOf("value").xmap(RefundEffect::new, RefundEffect::value);

    @Override
    public MapCodec<RefundEffect> codec() {
        return CODEC;
    }
}
