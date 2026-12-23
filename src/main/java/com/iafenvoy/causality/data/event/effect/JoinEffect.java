package com.iafenvoy.causality.data.event.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

public record JoinEffect(String roster) implements BuiltinEffect {
    public static final MapCodec<JoinEffect> CODEC = Codec.STRING.fieldOf("roster").xmap(JoinEffect::new, JoinEffect::roster);

    @Override
    public MapCodec<JoinEffect> codec() { return CODEC; }
}
