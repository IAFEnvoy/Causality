package com.iafenvoy.causality.data.event.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public record AttendanceEffect(String roster, String fact) implements BuiltinEffect {
    public static final MapCodec<AttendanceEffect> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("roster").forGetter(AttendanceEffect::roster),
            Codec.STRING.fieldOf("fact").forGetter(AttendanceEffect::fact)
    ).apply(i, AttendanceEffect::new));

    @Override
    public MapCodec<AttendanceEffect> codec() { return CODEC; }
}
