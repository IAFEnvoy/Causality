package com.iafenvoy.causality.data.event.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

public record RelationCondition(String value) implements BuiltinCondition {
    public static final MapCodec<RelationCondition> CODEC = Codec.STRING.fieldOf("value").xmap(RelationCondition::new, RelationCondition::value);

    @Override
    public MapCodec<RelationCondition> codec() { return CODEC; }
}
