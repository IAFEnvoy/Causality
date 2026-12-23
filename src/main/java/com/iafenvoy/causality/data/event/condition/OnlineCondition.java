package com.iafenvoy.causality.data.event.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

public record OnlineCondition(boolean value) implements BuiltinCondition {
    public static final MapCodec<OnlineCondition> CODEC = Codec.BOOL.fieldOf("value").xmap(OnlineCondition::new, OnlineCondition::value);

    @Override
    public MapCodec<OnlineCondition> codec() {
        return CODEC;
    }
}
