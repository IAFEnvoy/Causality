package com.iafenvoy.causality.data.simulation;

import com.iafenvoy.causality.data.DefinitionFields;
import com.iafenvoy.causality.data.calendar.CalendarInterval;
import com.iafenvoy.causality.data.calendar.Epoch;
import com.iafenvoy.causality.data.calendar.builtin.FixedCalendar;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;

import java.util.*;

/**
 * Configuration for sealed regional supplements; no world objects are spawned.
 */
public record RegionalPolicy(String every, List<String> choices, Map<Identifier, List<String>> milestones,
                             int limit, List<Entity> entities) {
    private static final Codec<List<String>> CHOICES = Codec.string(1, 256).listOf(1, 256).xmap(List::copyOf, List::copyOf);

    public RegionalPolicy(String every, List<String> choices, Map<Identifier, List<String>> milestones, int limit) {
        this(every, choices, milestones, limit, List.of());
    }

    public RegionalPolicy {
        CalendarInterval.parse(FixedCalendar.DEFAULT, Epoch.DEFAULT, every);
        choices = checked(choices);
        Map<Identifier, List<String>> copy = new HashMap<>();
        milestones.forEach((k, v) -> copy.put(Objects.requireNonNull(k), checked(v)));
        milestones = Map.copyOf(copy);
        entities = List.copyOf(entities);
        if (limit < 1 || limit > 16384 || entities.size() > 256)
            throw new IllegalArgumentException("Regional limit out of bounds");
        Set<String> seen = new HashSet<>();
        for (Entity entity : entities) {
            if (seen.contains(entity.id()) || entity.predecessor().filter(p -> !seen.contains(p)).isPresent())
                throw new IllegalArgumentException("Duplicate id or predecessor must appear earlier: " + entity.id());
            seen.add(entity.id());
        }
    }

    public boolean tracks(Identifier signal) {
        if (this.milestones.containsKey(signal)) return true;
        for (Entity entity : this.entities)
            if (entity.requires.contains(signal) || entity.forbids.contains(signal)) return true;
        return false;
    }

    private static List<String> checked(List<String> values) {
        if (values.isEmpty() || values.size() > 256 || values.stream().anyMatch(s -> s == null || s.isBlank() || s.length() > 256))
            throw new IllegalArgumentException("Expected 1..256 nonblank choices of at most 256 characters");
        return List.copyOf(values);
    }

    public record Entity(String id, String kind, List<String> names, String lifespan, List<Identifier> requires,
                         List<Identifier> forbids, Optional<String> predecessor) {
        public static final Codec<Entity> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("id").forGetter(Entity::id),
                Codec.STRING.fieldOf("kind").forGetter(Entity::kind),
                CHOICES.fieldOf("names").forGetter(Entity::names),
                DefinitionFields.DURATION.fieldOf("lifespan").forGetter(Entity::lifespan),
                Identifier.CODEC.listOf().optionalFieldOf("requires", List.of()).forGetter(Entity::requires),
                Identifier.CODEC.listOf().optionalFieldOf("forbids", List.of()).forGetter(Entity::forbids),
                Codec.STRING.optionalFieldOf("predecessor").forGetter(Entity::predecessor)
        ).apply(i, Entity::new));

        public Entity {
            //FIXME::
            if (!id.matches("[a-z0-9_./-]{1,128}") || !Set.of("entity", "ruin", "inheritance", "person").contains(kind))
                throw new IllegalArgumentException("Invalid regional entity id or kind: " + id);
            names = checked(names);
            requires = List.copyOf(requires);
            forbids = List.copyOf(forbids);
            if (!Collections.disjoint(requires, forbids))
                throw new IllegalArgumentException("Conflicting global constraints: " + id);
            CalendarInterval.parse(FixedCalendar.DEFAULT, Epoch.DEFAULT, lifespan);
        }
    }

    public static final Codec<RegionalPolicy> CODEC = RecordCodecBuilder.create(i -> i.group(
            DefinitionFields.DURATION.fieldOf("every").forGetter(RegionalPolicy::every),
            CHOICES.fieldOf("choices").forGetter(RegionalPolicy::choices),
            Codec.unboundedMap(Identifier.CODEC, CHOICES).optionalFieldOf("milestones", Map.of()).forGetter(RegionalPolicy::milestones),
            Codec.intRange(1, 16384).optionalFieldOf("limit", 1024).forGetter(RegionalPolicy::limit),
            Entity.CODEC.listOf(0, 256).optionalFieldOf("entities", List.of()).forGetter(RegionalPolicy::entities)
    ).apply(i, RegionalPolicy::new));
}
