package com.iafenvoy.causality.data.event.condition;

import com.mojang.serialization.MapCodec;
import net.minecraft.resources.Identifier;

public record CapacityCondition(Identifier objectType) implements BuiltinCondition {
    public static final MapCodec<CapacityCondition> CODEC = Identifier.CODEC.fieldOf("object_type").xmap(CapacityCondition::new, CapacityCondition::objectType);

    @Override
    public MapCodec<CapacityCondition> codec() { return CODEC; }
}
