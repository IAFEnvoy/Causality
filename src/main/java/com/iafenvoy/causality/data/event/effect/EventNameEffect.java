package com.iafenvoy.causality.data.event.effect;

import com.iafenvoy.saturn.data.naming.LocalizedName;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;

import java.util.List;
import java.util.Map;

public record EventNameEffect(EventNameEffect.Title value) implements BuiltinEffect {
    public record Title(Identifier pool, List<LocalizedName> patterns) {
        public static final Codec<Title> CODEC = RecordCodecBuilder.create(i -> i.group(
                Identifier.CODEC.fieldOf("pool").forGetter(Title::pool),
                LocalizedName.CODEC.listOf(1, 128).optionalFieldOf("patterns", List.of(new LocalizedName(Map.of("en_us", "{stem}")))).forGetter(Title::patterns)
        ).apply(i, Title::new));
    }

    public static final MapCodec<EventNameEffect> CODEC = EventNameEffect.Title.CODEC.fieldOf("value").xmap(EventNameEffect::new, EventNameEffect::value);

    @Override
    public MapCodec<EventNameEffect> codec() { return CODEC; }
}
