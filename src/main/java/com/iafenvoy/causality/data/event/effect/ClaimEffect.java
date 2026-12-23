package com.iafenvoy.causality.data.event.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

public record ClaimEffect(String roster) implements BuiltinEffect {
    public static final MapCodec<ClaimEffect> CODEC = Codec.STRING.fieldOf("roster").xmap(ClaimEffect::new, ClaimEffect::roster);

    @Override
    public MapCodec<ClaimEffect> codec() { return CODEC; }
}
