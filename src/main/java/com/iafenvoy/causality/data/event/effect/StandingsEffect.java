package com.iafenvoy.causality.data.event.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public record StandingsEffect(String roster, String round, int bound) implements BuiltinEffect {
    public static final MapCodec<StandingsEffect> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("roster").forGetter(StandingsEffect::roster),
            Codec.STRING.fieldOf("round").forGetter(StandingsEffect::round),
            Codec.intRange(1, 1000000).fieldOf("bound").forGetter(StandingsEffect::bound)
    ).apply(i, StandingsEffect::new));

    @Override
    public MapCodec<StandingsEffect> codec() { return CODEC; }
}
