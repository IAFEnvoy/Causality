package com.iafenvoy.causality.data.event.effect;

import com.iafenvoy.saturn.data.cost.Cost;
import com.iafenvoy.saturn.data.cost.builtin.ResourceCost;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;

public record CostEffect(Cost value) implements BuiltinEffect {
    public static final MapCodec<CostEffect> CODEC = Cost.TYPED_CODEC.validate(cost -> cost instanceof ResourceCost ? DataResult.success(cost) : DataResult.error(() -> "Expected saturn:resource")).fieldOf("value").xmap(CostEffect::new, CostEffect::value);

    @Override
    public MapCodec<CostEffect> codec() {
        return CODEC;
    }
}
