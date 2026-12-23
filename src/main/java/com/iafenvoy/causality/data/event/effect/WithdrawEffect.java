package com.iafenvoy.causality.data.event.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

public record WithdrawEffect(String roster) implements BuiltinEffect {
    public static final MapCodec<WithdrawEffect> CODEC = Codec.STRING.fieldOf("roster").xmap(WithdrawEffect::new, WithdrawEffect::roster);

    @Override
    public MapCodec<WithdrawEffect> codec() { return CODEC; }
}
