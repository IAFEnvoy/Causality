package com.iafenvoy.causality.data.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * A frozen historical fact, scoped by its containing region. Never a live WorldObject.
 */
public record RegionalEntity(String id, String kind, String name, long born, long ended,
                             Optional<String> predecessor, List<Long> causes) {
    public static final Codec<RegionalEntity> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("id").forGetter(RegionalEntity::id),
            Codec.STRING.fieldOf("kind").forGetter(RegionalEntity::kind),
            Codec.STRING.fieldOf("name").forGetter(RegionalEntity::name),
            Codec.LONG.fieldOf("born").forGetter(RegionalEntity::born),
            Codec.LONG.fieldOf("ended").forGetter(RegionalEntity::ended),
            Codec.STRING.optionalFieldOf("predecessor").forGetter(RegionalEntity::predecessor),
            Codec.LONG.listOf().fieldOf("causes").forGetter(RegionalEntity::causes)
    ).apply(i, RegionalEntity::new));

    public RegionalEntity {
        if (id.isBlank() || name.isBlank() || born >= ended || !Set.of("entity", "ruin", "inheritance", "person").contains(kind))
            throw new IllegalArgumentException("Invalid regional entity: " + id);
        predecessor = Objects.requireNonNull(predecessor);
        causes = List.copyOf(causes);
    }
}
