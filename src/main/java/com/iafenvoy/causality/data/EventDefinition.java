package com.iafenvoy.causality.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.iafenvoy.causality.RuleApi;
import com.iafenvoy.causality.registry.CausalityResourceKeys;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryFixedCodec;
import net.minecraft.util.ExtraCodecs;

import java.util.List;
import java.util.Map;
import java.util.Optional;

public record EventDefinition(Scope scope, Map<String, JsonElement> facts, List<Rule> rules) {
    public static final Codec<EventDefinition> CODEC = RecordCodecBuilder.create(i -> i.group(
            Scope.CODEC.fieldOf("scope").forGetter(EventDefinition::scope),
            Codec.unboundedMap(Codec.STRING, ExtraCodecs.JSON).optionalFieldOf("facts", Map.of()).forGetter(EventDefinition::facts),
            Rule.CODEC.listOf().fieldOf("rules").forGetter(EventDefinition::rules)
    ).apply(i, EventDefinition::new));

    public record Scope(String kind, Optional<Holder<ObjectDefinition>> type, JsonObject select) {
        private static JsonObject defaultSelection() {
            JsonObject node = new JsonObject();
            node.addProperty("type", "causality:one");
            return node;
        }
        public static final Codec<Scope> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("kind").forGetter(Scope::kind),
                RegistryFixedCodec.create(CausalityResourceKeys.OBJECT).optionalFieldOf("type").forGetter(Scope::type),
                RuleApi.NODE_CODEC.optionalFieldOf("select", defaultSelection()).forGetter(Scope::select)
        ).apply(i, Scope::new));
    }

    public record Rule(String id, Optional<Identifier> on, Optional<JsonElement> changed, Optional<String> every,
                       Optional<JsonObject> when, List<JsonObject> then, String level) {
        public static final Codec<Rule> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("id").forGetter(Rule::id),
                Identifier.CODEC.optionalFieldOf("on").forGetter(Rule::on),
                ExtraCodecs.JSON.optionalFieldOf("changed").forGetter(Rule::changed),
                DataCodecs.DURATION.optionalFieldOf("every").forGetter(Rule::every),
                RuleApi.NODE_CODEC.optionalFieldOf("when").forGetter(Rule::when),
                RuleApi.NODE_CODEC.listOf().fieldOf("then").forGetter(Rule::then),
                Codec.STRING.optionalFieldOf("level", "normal").forGetter(Rule::level)
        ).apply(i, Rule::new));
    }
}
