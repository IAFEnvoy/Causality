package com.iafenvoy.causality.data.event.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public record DepositEffect(String key, int amount) implements BuiltinEffect {
    public static final MapCodec<DepositEffect> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("key").forGetter(DepositEffect::key),
            Codec.intRange(1, 64).fieldOf("amount").forGetter(DepositEffect::amount)
    ).apply(i, DepositEffect::new));

    @Override
    public MapCodec<DepositEffect> codec() { return CODEC; }
}
