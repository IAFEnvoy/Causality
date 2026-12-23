package com.iafenvoy.causality.data.event.effect;

import com.iafenvoy.causality.api.RuleApi;
import com.mojang.serialization.MapCodec;
import net.minecraft.resources.Identifier;

public record EmitEffect(Identifier signal) implements BuiltinEffect {
    public static final MapCodec<EmitEffect> CODEC = Identifier.CODEC.fieldOf("signal").xmap(EmitEffect::new, EmitEffect::signal);

    @Override
    public MapCodec<EmitEffect> codec() { return CODEC; }

    @Override
    public void validate(RuleApi.References references) { references.signal(this.signal.toString()); }
}
