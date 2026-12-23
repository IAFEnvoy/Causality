package com.iafenvoy.causality.data.event.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

public record ZoneCondition(String value) implements BuiltinCondition {
    public static final MapCodec<ZoneCondition> CODEC = Codec.STRING.fieldOf("value").xmap(ZoneCondition::new, ZoneCondition::value);

    @Override
    public MapCodec<ZoneCondition> codec() { return CODEC; }
}
