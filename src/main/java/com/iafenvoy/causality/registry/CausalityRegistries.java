package com.iafenvoy.causality.registry;

import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.RuleApi;
import com.iafenvoy.causality.calendar.CalendarSystem;
import com.iafenvoy.causality.calendar.FixedCalendar;
import com.iafenvoy.causality.calendar.GregorianCalendar;
import com.mojang.serialization.MapCodec;
import com.iafenvoy.causality.data.NameFallback;
import com.iafenvoy.causality.data.RegionProvider;
import com.mojang.serialization.Lifecycle;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.NewRegistryEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber
public final class CausalityRegistries {
    public static final Registry<MapCodec<? extends RuleApi.Condition>> CONDITION_TYPE = new MappedRegistry<>(CausalityResourceKeys.CONDITION_TYPE, Lifecycle.stable());
    public static final Registry<MapCodec<? extends RuleApi.Effect>> EFFECT_TYPE = new MappedRegistry<>(CausalityResourceKeys.EFFECT_TYPE, Lifecycle.stable());
    public static final Registry<MapCodec<? extends RuleApi.Selector>> SELECTOR_TYPE = new MappedRegistry<>(CausalityResourceKeys.SELECTOR_TYPE, Lifecycle.stable());
    public static final Registry<MapCodec<? extends CalendarSystem>> CALENDAR_SYSTEM =
            new MappedRegistry<>(CausalityResourceKeys.CALENDAR_SYSTEM, Lifecycle.stable());
    public static final Registry<RegionProvider> REGION_PROVIDER = new MappedRegistry<>(CausalityResourceKeys.REGION_PROVIDER, Lifecycle.stable());
    public static final Registry<NameFallback> NAME_FALLBACK = new MappedRegistry<>(CausalityResourceKeys.NAME_FALLBACK, Lifecycle.stable());

    @SubscribeEvent
    public static void newRegistries(NewRegistryEvent event) {
        event.register(CONDITION_TYPE);
        event.register(EFFECT_TYPE);
        event.register(SELECTOR_TYPE);
        event.register(CALENDAR_SYSTEM);
        event.register(REGION_PROVIDER);
        event.register(NAME_FALLBACK);
    }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        com.iafenvoy.causality.runtime.WorldRules.register(event);
        com.iafenvoy.causality.runtime.Rules.register(event);
        event.register(CausalityResourceKeys.CALENDAR_SYSTEM, entries -> {
            entries.register(Causality.id("fixed"), FixedCalendar.CODEC);
            entries.register(Causality.id("gregorian"), GregorianCalendar.CODEC);
        });
        event.register(CausalityResourceKeys.REGION_PROVIDER, entries -> {
            entries.register(Causality.id("dimension"), RegionProvider.GRID);
            entries.register(Causality.id("whole_dimension"), RegionProvider.WHOLE_DIMENSION);
            entries.register(Identifier.parse("sect:atlas"), RegionProvider.ATLAS);
        });
        event.register(CausalityResourceKeys.NAME_FALLBACK, entries -> {
            entries.register(Causality.id("profile_name"), NameFallback.PROFILE);
            entries.register(Causality.id("anonymous"), NameFallback.ANONYMOUS);
        });
    }
}
