package com.iafenvoy.causality.data.event.condition;

import com.iafenvoy.causality.data.event.FactValue;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public record NeCondition(String fact, FactValue value) implements BuiltinCondition {
    public static final MapCodec<NeCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("fact").forGetter(NeCondition::fact),
            FactValue.CODEC.fieldOf("value").forGetter(NeCondition::value)
    ).apply(i, NeCondition::new));

    @Override
    public MapCodec<NeCondition> codec() { return CODEC; }
}
