package com.iafenvoy.causality.data.event.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.List;

public record RankEffect(String fact, List<String> scores) implements BuiltinEffect {
    public static final MapCodec<RankEffect> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("fact").forGetter(RankEffect::fact),
            Codec.STRING.listOf().fieldOf("scores").forGetter(RankEffect::scores)
    ).apply(i, RankEffect::new));

    @Override
    public MapCodec<RankEffect> codec() { return CODEC; }
}
