package com.iafenvoy.causality.data.event.effect;

import com.iafenvoy.causality.data.history.ChronicleText;
import com.mojang.serialization.MapCodec;

public record ChronicleEffect(ChronicleText value) implements BuiltinEffect {
    public static final MapCodec<ChronicleEffect> CODEC = ChronicleText.CODEC.fieldOf("value").xmap(ChronicleEffect::new, ChronicleEffect::value);

    @Override
    public MapCodec<ChronicleEffect> codec() { return CODEC; }
}
