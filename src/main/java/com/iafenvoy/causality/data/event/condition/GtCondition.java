package com.iafenvoy.causality.data.event.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public record GtCondition(String fact, int amount) implements BuiltinCondition {
    public static final MapCodec<GtCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("fact").forGetter(GtCondition::fact),
            Codec.INT.fieldOf("amount").forGetter(GtCondition::amount)
    ).apply(i, GtCondition::new));

    @Override
    public MapCodec<GtCondition> codec() { return CODEC; }
}
