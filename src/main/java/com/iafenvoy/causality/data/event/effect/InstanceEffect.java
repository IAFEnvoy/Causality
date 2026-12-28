package com.iafenvoy.causality.data.event.effect;

import com.iafenvoy.causality.data.DefinitionFields;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;

import java.util.Optional;
import java.util.Set;

public record InstanceEffect(Identifier series, String action, String stage, Optional<String> host,
                  Optional<String> delay, Optional<Identifier> onDue, String key, long edition,
                  Optional<String> participant, Optional<String> result) implements BuiltinEffect {
    public static final MapCodec<InstanceEffect> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Identifier.CODEC.fieldOf("series").forGetter(InstanceEffect::series),
            Codec.STRING.fieldOf("action").forGetter(InstanceEffect::action),
            Codec.string(1, 64).optionalFieldOf("stage", "open").forGetter(InstanceEffect::stage),
            Codec.STRING.optionalFieldOf("host").forGetter(InstanceEffect::host),
            DefinitionFields.DURATION.optionalFieldOf("delay").forGetter(InstanceEffect::delay),
            Identifier.CODEC.optionalFieldOf("on_due").forGetter(InstanceEffect::onDue),
            Codec.STRING.optionalFieldOf("key", "").forGetter(InstanceEffect::key),
            Codec.LONG.optionalFieldOf("edition", 0L).forGetter(InstanceEffect::edition),
            Codec.STRING.optionalFieldOf("participant").forGetter(InstanceEffect::participant),
            Codec.STRING.optionalFieldOf("result").forGetter(InstanceEffect::result)
    ).apply(i, InstanceEffect::new));

    public InstanceEffect {
        if (!Set.of("open", "advance", "postpone", "cancel", "finish", "claim", "join", "result").contains(action)
                || Set.of("absent", "active", "finished", "cancelled", "unclaimed").contains(stage)
                || action.equals("open") && delay.isPresent() != onDue.isPresent()
                || edition < 0 || action.equals("open") && edition != 0
                || key.equals("$due") && (edition != 0 || action.equals("open"))
                || !Set.of("open", "advance", "postpone").contains(action) && (delay.isPresent() || onDue.isPresent())
                || action.equals("advance") && onDue.isPresent() && delay.isEmpty()
                || Set.of("join", "result").contains(action) && participant.isEmpty()
                || action.equals("result") && (result.isEmpty() || result.get().isEmpty())
                || action.equals("postpone") && delay.isEmpty())
            throw new IllegalArgumentException("Invalid instance transition " + series);
    }

    @Override
    public MapCodec<InstanceEffect> codec() { return CODEC; }
}
