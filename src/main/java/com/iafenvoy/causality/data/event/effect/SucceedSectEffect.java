package com.iafenvoy.causality.data.event.effect;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

public record SucceedSectEffect(String value) implements BuiltinEffect {
    public static final MapCodec<SucceedSectEffect> CODEC = Codec.STRING.fieldOf("value").xmap(SucceedSectEffect::new, SucceedSectEffect::value);

    @Override
    public MapCodec<SucceedSectEffect> codec() { return CODEC; }
}
