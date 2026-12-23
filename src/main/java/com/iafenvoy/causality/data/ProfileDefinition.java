package com.iafenvoy.causality.data;

import com.iafenvoy.saturn.data.trigger.Trigger;
import com.iafenvoy.saturn.data.trigger.builtin.BuiltinTrigger;
import com.iafenvoy.saturn.registry.SaturnRegistries;
import com.iafenvoy.causality.data.calendar.CalendarDefinition;
import com.iafenvoy.causality.data.event.EventDefinition;
import com.iafenvoy.causality.data.history.HistoryDefinition;
import com.iafenvoy.causality.data.history.NameFallback;
import com.iafenvoy.causality.data.simulation.SimulationDefinition;
import com.iafenvoy.causality.data.world.ObjectDefinition;
import com.iafenvoy.causality.registry.CausalityRegistries;
import com.iafenvoy.causality.registry.CausalityResourceKeys;
import com.iafenvoy.saturn.data.naming.LocalizedName;
import com.iafenvoy.saturn.data.naming.NamePool;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryFixedCodec;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

public record ProfileDefinition(Identity identity, History history, Optional<Presentation> presentation,
                                List<Holder<EventDefinition>> entries,
                                Optional<Holder<SimulationDefinition>> simulation,
                                Map<Identifier, Trigger> triggers, List<Identifier> choices,
                                Optional<Holder<CalendarDefinition>> calendar,
                                Optional<List<Holder<ObjectDefinition>>> objects,
                                Optional<List<Holder<NamePool>>> namePools, String nameLanguage) {
    // BuiltinTrigger.codec() creates a fresh unit codec rather than returning the registered instance.
    private static final Codec<Trigger> TRIGGER = SaturnRegistries.TRIGGER_TYPE.byNameCodec().dispatch("type",
            trigger -> trigger instanceof BuiltinTrigger(Identifier signalType)
                    ? SaturnRegistries.TRIGGER_TYPE.getValue(signalType) : trigger.codec(),
            Function.identity());

    public static final Codec<ProfileDefinition> CODEC = RecordCodecBuilder.create(i -> i.group(
            Identity.CODEC.optionalFieldOf("identity", Identity.DEFAULT).forGetter(ProfileDefinition::identity),
            History.CODEC.optionalFieldOf("history", History.NONE).forGetter(ProfileDefinition::history),
            Presentation.CODEC.optionalFieldOf("presentation").forGetter(ProfileDefinition::presentation),
            RegistryFixedCodec.create(CausalityResourceKeys.EVENT).listOf().optionalFieldOf("entries", List.of()).forGetter(ProfileDefinition::entries),
            RegistryFixedCodec.create(CausalityResourceKeys.SIMULATION).optionalFieldOf("simulation").forGetter(ProfileDefinition::simulation),
            Codec.unboundedMap(Identifier.CODEC, TRIGGER).optionalFieldOf("triggers", Map.of()).forGetter(ProfileDefinition::triggers),
            Identifier.CODEC.listOf().optionalFieldOf("choices", List.of()).forGetter(ProfileDefinition::choices),
            RegistryFixedCodec.create(CausalityResourceKeys.CALENDAR).optionalFieldOf("calendar").forGetter(ProfileDefinition::calendar),
            RegistryFixedCodec.create(CausalityResourceKeys.OBJECT).listOf().optionalFieldOf("objects").forGetter(ProfileDefinition::objects),
            NamePool.HOLDER_CODEC.listOf().optionalFieldOf("name_pools").forGetter(ProfileDefinition::namePools),
            LocalizedName.LANGUAGE.optionalFieldOf("name_language", "en_us").forGetter(ProfileDefinition::nameLanguage)
    ).apply(i, ProfileDefinition::new));

    public record Identity(boolean enabled, int maxCodepoints, NameFallback fallback) {
        public static final Identity DEFAULT = new Identity(true, 16, NameFallback.PROFILE);
        public static final Codec<Identity> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.BOOL.optionalFieldOf("enabled", true).forGetter(Identity::enabled),
                Codec.intRange(1, 64).optionalFieldOf("max_codepoints", 16).forGetter(Identity::maxCodepoints),
                CausalityRegistries.NAME_FALLBACK.byNameCodec().optionalFieldOf("fallback", NameFallback.PROFILE).forGetter(Identity::fallback)
        ).apply(i, Identity::new));
    }

    public record History(boolean enabled, Optional<Holder<HistoryDefinition>> definition,
                          Optional<Continuous> simulation) {
        public static final History NONE = new History(false, Optional.empty(), Optional.empty());
        public static final Codec<History> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.BOOL.optionalFieldOf("enabled", true).forGetter(History::enabled),
                RegistryFixedCodec.create(CausalityResourceKeys.HISTORY).optionalFieldOf("definition").forGetter(History::definition),
                Continuous.CODEC.optionalFieldOf("simulation").forGetter(History::simulation)
        ).apply(i, History::new));
    }

    public record Continuous(String duration) {
        public static final Codec<Continuous> CODEC = DataCodecs.DURATION.fieldOf("duration").xmap(Continuous::new, Continuous::duration).codec();
    }

    public record Presentation(Optional<String> loading) {
        public static final Codec<Presentation> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.optionalFieldOf("loading").forGetter(Presentation::loading)
        ).apply(i, Presentation::new));
    }
}
