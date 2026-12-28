package com.iafenvoy.causality.data.event;

import com.iafenvoy.causality.api.RuleApi;
import com.iafenvoy.causality.data.DefinitionFields;
import com.iafenvoy.causality.data.event.selector.OneSelector;
import com.iafenvoy.causality.data.event.selector.PairSelector;
import com.iafenvoy.causality.data.event.selector.AllSelector;
import com.iafenvoy.causality.data.world.ObjectDefinition;
import com.iafenvoy.causality.registry.CausalityResourceKeys;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryFixedCodec;

import java.util.List;
import java.util.Map;
import java.util.Optional;

public record EventDefinition(Scope scope, Map<String, FactValue> facts, List<Rule> rules) {
    public static final Codec<EventDefinition> CODEC = RecordCodecBuilder.create(i -> i.group(
            Scope.CODEC.fieldOf("scope").forGetter(EventDefinition::scope),
            Codec.unboundedMap(Codec.STRING, FactValue.CODEC).optionalFieldOf("facts", Map.of()).forGetter(EventDefinition::facts),
            Rule.CODEC.listOf().fieldOf("rules").forGetter(EventDefinition::rules)
    ).apply(i, EventDefinition::new));

    public record Scope(String kind, Optional<Holder<ObjectDefinition>> type, RuleApi.Selector select) {
        public static final Codec<Scope> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("kind").forGetter(Scope::kind),
                RegistryFixedCodec.create(CausalityResourceKeys.OBJECT).optionalFieldOf("type").forGetter(Scope::type),
                RuleApi.Selector.CODEC.optionalFieldOf("select", OneSelector.INSTANCE).forGetter(Scope::select)
        ).apply(i, Scope::new));

        public String selection() {
            if (this.select instanceof PairSelector) return "pair";
            return this.select instanceof AllSelector ? "all" : "one";
        }

    }

    public record Rule(String id, Optional<Identifier> on, Optional<String> changed, Optional<String> every,
                       Optional<RuleApi.Condition> when, List<RuleApi.Effect> then, String level) {
        public static final Codec<Rule> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("id").forGetter(Rule::id),
                Identifier.CODEC.optionalFieldOf("on").forGetter(Rule::on),
                Codec.STRING.optionalFieldOf("changed").forGetter(Rule::changed),
                DefinitionFields.DURATION.optionalFieldOf("every").forGetter(Rule::every),
                RuleApi.Condition.CODEC.optionalFieldOf("when").forGetter(Rule::when),
                RuleApi.Effect.CODEC.listOf().fieldOf("then").forGetter(Rule::then),
                Codec.STRING.optionalFieldOf("level", "normal").forGetter(Rule::level)
        ).apply(i, Rule::new));
    }
}
