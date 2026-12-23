package com.iafenvoy.causality.data.event.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

public record MemberCondition(String roster) implements BuiltinCondition {
    public static final MapCodec<MemberCondition> CODEC = Codec.STRING.fieldOf("roster").xmap(MemberCondition::new, MemberCondition::roster);

    @Override
    public MapCodec<MemberCondition> codec() { return CODEC; }
}
