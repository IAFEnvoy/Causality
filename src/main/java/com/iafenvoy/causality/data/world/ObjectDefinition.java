package com.iafenvoy.causality.data.world;

import com.iafenvoy.causality.data.DefinitionFields;
import com.iafenvoy.saturn.data.naming.NamePool;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;

import java.util.List;
import java.util.Map;
import java.util.Optional;

public record ObjectDefinition(Holder<NamePool> names, Map<String, Integer> facts,
                               Map<String, GrowthRule> growth, int limit, List<String> regions) {
    public static final Codec<ObjectDefinition> CODEC = RecordCodecBuilder.create(i -> i.group(
            NamePool.HOLDER_CODEC.fieldOf("names").forGetter(ObjectDefinition::names),
            Codec.unboundedMap(Codec.STRING, Codec.INT).fieldOf("facts").forGetter(ObjectDefinition::facts),
            Codec.unboundedMap(Codec.STRING, GrowthRule.CODEC).optionalFieldOf("growth", Map.of()).forGetter(ObjectDefinition::growth),
            Codec.intRange(1, 4096).optionalFieldOf("limit", 128).forGetter(ObjectDefinition::limit),
            Codec.STRING.listOf().optionalFieldOf("regions", List.of()).forGetter(ObjectDefinition::regions)
    ).apply(i, ObjectDefinition::new));

    public record GrowthRule(String every, int amount, Optional<Integer> threshold, Optional<Identifier> signal) {
        public static final Codec<GrowthRule> CODEC = RecordCodecBuilder.<GrowthRule>create(i -> i.group(
                DefinitionFields.DURATION.fieldOf("every").forGetter(GrowthRule::every),
                Codec.INT.fieldOf("amount").forGetter(GrowthRule::amount),
                Codec.INT.optionalFieldOf("threshold").forGetter(GrowthRule::threshold),
                Identifier.CODEC.optionalFieldOf("signal").forGetter(GrowthRule::signal)
        ).apply(i, GrowthRule::new)).validate(rule -> rule.amount != 0 && rule.threshold.isPresent() == rule.signal.isPresent()
                ? DataResult.success(rule) : DataResult.error(() -> "Growth requires a nonzero amount and paired threshold/signal"));
    }
}
