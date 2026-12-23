package com.iafenvoy.causality.data.event.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;

public record LinkedCondition(Identifier kind, String from, String to, int minimum) implements BuiltinCondition {
    public static final MapCodec<LinkedCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Identifier.CODEC.fieldOf("kind").forGetter(LinkedCondition::kind),
            Codec.STRING.optionalFieldOf("from", "self").forGetter(LinkedCondition::from),
            Codec.STRING.optionalFieldOf("to", "target").forGetter(LinkedCondition::to),
            Codec.INT.optionalFieldOf("minimum", Integer.MIN_VALUE).forGetter(LinkedCondition::minimum)
    ).apply(i, LinkedCondition::new));

    @Override
    public MapCodec<LinkedCondition> codec() {
        return CODEC;
    }
}
