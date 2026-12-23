package com.iafenvoy.causality.data.event.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

public record WinnerCondition(String roster) implements BuiltinCondition {
    public static final MapCodec<WinnerCondition> CODEC = Codec.STRING.fieldOf("roster").xmap(WinnerCondition::new, WinnerCondition::roster);

    @Override
    public MapCodec<WinnerCondition> codec() { return CODEC; }
}
