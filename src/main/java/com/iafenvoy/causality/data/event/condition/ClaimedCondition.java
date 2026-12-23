package com.iafenvoy.causality.data.event.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

public record ClaimedCondition(String roster) implements BuiltinCondition {
    public static final MapCodec<ClaimedCondition> CODEC = Codec.STRING.fieldOf("roster").xmap(ClaimedCondition::new, ClaimedCondition::roster);

    @Override
    public MapCodec<ClaimedCondition> codec() {
        return CODEC;
    }
}
