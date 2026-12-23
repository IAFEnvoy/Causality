package com.iafenvoy.causality.data.event.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public record StatCondition(String stat, String comparison, int amount) implements BuiltinCondition {
    public static final MapCodec<StatCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("stat").forGetter(StatCondition::stat),
            Codec.STRING.fieldOf("comparison").forGetter(StatCondition::comparison),
            Codec.INT.fieldOf("amount").forGetter(StatCondition::amount)
    ).apply(i, StatCondition::new));

    @Override
    public MapCodec<StatCondition> codec() { return CODEC; }
}
