package com.iafenvoy.causality.data.event.effect;

import com.iafenvoy.causality.api.RuleApi;
import com.iafenvoy.causality.data.DefinitionFields;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;

public record ScheduleEffect(String key, String delay, Identifier signal) implements BuiltinEffect {
    public static final MapCodec<ScheduleEffect> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("key").forGetter(ScheduleEffect::key),
            DefinitionFields.DURATION.fieldOf("delay").forGetter(ScheduleEffect::delay),
            Identifier.CODEC.fieldOf("signal").forGetter(ScheduleEffect::signal)
    ).apply(i, ScheduleEffect::new));

    @Override
    public MapCodec<ScheduleEffect> codec() { return CODEC; }

    @Override
    public void validate(RuleApi.References references) { references.signal(this.signal.toString()); }
}
