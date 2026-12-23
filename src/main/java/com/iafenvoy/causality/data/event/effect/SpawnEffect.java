package com.iafenvoy.causality.data.event.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;

public record SpawnEffect(Identifier objectType, int count) implements BuiltinEffect {
    public static final MapCodec<SpawnEffect> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Identifier.CODEC.fieldOf("object_type").forGetter(SpawnEffect::objectType),
            Codec.intRange(1, 256).fieldOf("count").forGetter(SpawnEffect::count)
    ).apply(i, SpawnEffect::new));

    @Override
    public MapCodec<SpawnEffect> codec() { return CODEC; }
}
