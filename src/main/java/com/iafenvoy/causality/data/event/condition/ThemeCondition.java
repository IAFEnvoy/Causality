package com.iafenvoy.causality.data.event.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

public record ThemeCondition(String value) implements BuiltinCondition {
    public static final MapCodec<ThemeCondition> CODEC = Codec.STRING.fieldOf("value").xmap(ThemeCondition::new, ThemeCondition::value);

    @Override
    public MapCodec<ThemeCondition> codec() { return CODEC; }
}
