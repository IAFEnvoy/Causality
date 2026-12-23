package com.iafenvoy.causality.data.event.effect;

import com.iafenvoy.saturn.data.action.EntityAction;
import com.mojang.serialization.MapCodec;

public record SaturnEffect(EntityAction value) implements BuiltinEffect {
    public static final MapCodec<SaturnEffect> CODEC = EntityAction.SINGLE_CODEC.fieldOf("value").xmap(SaturnEffect::new, SaturnEffect::value);

    @Override
    public MapCodec<SaturnEffect> codec() { return CODEC; }
}
