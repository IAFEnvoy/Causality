package com.iafenvoy.causality.data.event.condition;

import com.iafenvoy.causality.data.event.FactValue;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public record FactCondition(String fact, FactValue value) implements BuiltinCondition {
    public static final MapCodec<FactCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("fact").forGetter(FactCondition::fact),
            FactValue.CODEC.fieldOf("value").forGetter(FactCondition::value)
    ).apply(i, FactCondition::new));

    @Override
    public MapCodec<FactCondition> codec() { return CODEC; }
}
