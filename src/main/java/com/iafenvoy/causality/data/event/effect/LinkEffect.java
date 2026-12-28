package com.iafenvoy.causality.data.event.effect;

import com.iafenvoy.causality.data.DefinitionFields;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;

import java.util.Optional;

public record LinkEffect(Identifier kind, String from, String to, boolean mutual, int strength,
            Optional<String> duration, boolean remove) implements BuiltinEffect {
    public static final MapCodec<LinkEffect> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Identifier.CODEC.fieldOf("kind").forGetter(LinkEffect::kind),
            Codec.STRING.optionalFieldOf("from", "self").forGetter(LinkEffect::from),
            Codec.STRING.optionalFieldOf("to", "target").forGetter(LinkEffect::to),
            Codec.BOOL.optionalFieldOf("mutual", false).forGetter(LinkEffect::mutual),
            Codec.INT.optionalFieldOf("strength", 1).forGetter(LinkEffect::strength),
            DefinitionFields.DURATION.optionalFieldOf("duration").forGetter(LinkEffect::duration),
            Codec.BOOL.optionalFieldOf("remove", false).forGetter(LinkEffect::remove)
    ).apply(i, LinkEffect::new));

    @Override
    public MapCodec<LinkEffect> codec() { return CODEC; }
}
