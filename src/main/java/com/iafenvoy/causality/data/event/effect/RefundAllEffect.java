package com.iafenvoy.causality.data.event.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

public record RefundAllEffect(String value) implements BuiltinEffect {
    public static final MapCodec<RefundAllEffect> CODEC = Codec.STRING.fieldOf("value").xmap(RefundAllEffect::new, RefundAllEffect::value);

    @Override
    public MapCodec<RefundAllEffect> codec() { return CODEC; }
}
