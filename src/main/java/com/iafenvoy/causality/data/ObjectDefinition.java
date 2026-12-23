package com.iafenvoy.causality.data;

import com.google.gson.JsonElement;
import com.iafenvoy.saturn.data.naming.NamePool;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.util.ExtraCodecs;

import java.util.List;
import java.util.Map;

public record ObjectDefinition(Holder<NamePool> names, Map<String, Integer> facts,
                               Map<String, List<JsonElement>> growth, int limit, List<String> regions) {
    public static final Codec<ObjectDefinition> CODEC = RecordCodecBuilder.create(i -> i.group(
            NamePool.HOLDER_CODEC.fieldOf("names").forGetter(ObjectDefinition::names),
            Codec.unboundedMap(Codec.STRING, Codec.INT).fieldOf("facts").forGetter(ObjectDefinition::facts),
            Codec.unboundedMap(Codec.STRING, ExtraCodecs.JSON.listOf()).optionalFieldOf("growth", Map.of()).forGetter(ObjectDefinition::growth),
            Codec.intRange(1, 4096).optionalFieldOf("limit", 128).forGetter(ObjectDefinition::limit),
            Codec.STRING.listOf().optionalFieldOf("regions", List.of()).forGetter(ObjectDefinition::regions)
    ).apply(i, ObjectDefinition::new));
}
