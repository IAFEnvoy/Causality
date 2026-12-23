package com.iafenvoy.causality.data.event.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;

import java.util.Optional;

public record StageCondition(Identifier series, String stage, String key, long edition,
             Optional<String> participant) implements BuiltinCondition {
    public static final MapCodec<StageCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Identifier.CODEC.fieldOf("series").forGetter(StageCondition::series),
            Codec.STRING.fieldOf("stage").forGetter(StageCondition::stage),
            Codec.STRING.optionalFieldOf("key", "").forGetter(StageCondition::key),
            Codec.LONG.optionalFieldOf("edition", 0L).forGetter(StageCondition::edition),
            Codec.STRING.optionalFieldOf("participant").forGetter(StageCondition::participant)
    ).apply(i, StageCondition::new));

    public StageCondition {
        if (edition < 0) throw new IllegalArgumentException("Negative edition");
    }

    @Override
    public MapCodec<StageCondition> codec() { return CODEC; }
}
