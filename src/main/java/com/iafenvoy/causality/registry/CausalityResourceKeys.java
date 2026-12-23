package com.iafenvoy.causality.registry;

import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.api.RuleApi;
import com.iafenvoy.causality.data.ProfileDefinition;
import com.iafenvoy.causality.data.calendar.CalendarDefinition;
import com.iafenvoy.causality.data.calendar.CalendarSystem;
import com.iafenvoy.causality.data.event.EventDefinition;
import com.iafenvoy.causality.data.history.HistoryDefinition;
import com.iafenvoy.causality.data.history.NameFallback;
import com.iafenvoy.causality.data.simulation.RegionProvider;
import com.iafenvoy.causality.data.simulation.SimulationDefinition;
import com.iafenvoy.causality.data.world.ObjectDefinition;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;

/**
 * Registry references bind during loading. Provider availability is checked when selecting a timeline.
 */
public final class CausalityResourceKeys {
    public static final ResourceKey<Registry<MapCodec<? extends RuleApi.Condition>>> CONDITION_TYPE = key("condition_type");
    public static final ResourceKey<Registry<MapCodec<? extends RuleApi.Effect>>> EFFECT_TYPE = key("effect_type");
    public static final ResourceKey<Registry<MapCodec<? extends RuleApi.Selector>>> SELECTOR_TYPE = key("selector_type");
    public static final ResourceKey<Registry<MapCodec<? extends CalendarSystem>>> CALENDAR_SYSTEM = key("calendar_system");
    public static final ResourceKey<Registry<RegionProvider>> REGION_PROVIDER = key("region_provider");
    public static final ResourceKey<Registry<NameFallback>> NAME_FALLBACK = key("name_fallback");

    public static final ResourceKey<Registry<ProfileDefinition>> PROFILE = key("profile");
    public static final ResourceKey<Registry<EventDefinition>> EVENT = key("event");
    public static final ResourceKey<Registry<SimulationDefinition>> SIMULATION = key("simulation");
    public static final ResourceKey<Registry<ObjectDefinition>> OBJECT = key("object_type");
    public static final ResourceKey<Registry<CalendarDefinition>> CALENDAR = key("calendar");
    public static final ResourceKey<Registry<HistoryDefinition>> HISTORY = key("history");

    /**
     * Shared by the creation UI and server-side translatable chat components.
     */
    public static Component profileName(Identifier id) {
        return Component.translatableWithFallback(id.toLanguageKey("causality.profile"), id.toString());
    }

    private static <T> ResourceKey<Registry<T>> key(String name) {
        return ResourceKey.createRegistryKey(Causality.id(name));
    }
}
