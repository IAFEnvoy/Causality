package com.iafenvoy.causality.registry;

import com.iafenvoy.causality.api.RuleApi;
import com.iafenvoy.causality.data.calendar.CalendarSystem;
import com.iafenvoy.causality.data.history.NameFallback;
import com.iafenvoy.causality.data.simulation.RegionProvider;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.Registry;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.NewRegistryEvent;
import net.neoforged.neoforge.registries.RegistryBuilder;

@EventBusSubscriber
public final class CausalityRegistries {
    public static final Registry<MapCodec<? extends RuleApi.Condition>> CONDITION_TYPE = new RegistryBuilder<>(CausalityResourceKeys.CONDITION_TYPE).create();
    public static final Registry<MapCodec<? extends RuleApi.Effect>> EFFECT_TYPE = new RegistryBuilder<>(CausalityResourceKeys.EFFECT_TYPE).create();
    public static final Registry<MapCodec<? extends RuleApi.Selector>> SELECTOR_TYPE = new RegistryBuilder<>(CausalityResourceKeys.SELECTOR_TYPE).create();
    public static final Registry<MapCodec<? extends CalendarSystem>> CALENDAR_SYSTEM = new RegistryBuilder<>(CausalityResourceKeys.CALENDAR_SYSTEM).create();
    public static final Registry<RegionProvider> REGION_PROVIDER = new RegistryBuilder<>(CausalityResourceKeys.REGION_PROVIDER).create();
    public static final Registry<NameFallback> NAME_FALLBACK = new RegistryBuilder<>(CausalityResourceKeys.NAME_FALLBACK).create();

    @SubscribeEvent
    public static void newRegistries(NewRegistryEvent event) {
        event.register(CONDITION_TYPE);
        event.register(EFFECT_TYPE);
        event.register(SELECTOR_TYPE);
        event.register(CALENDAR_SYSTEM);
        event.register(REGION_PROVIDER);
        event.register(NAME_FALLBACK);
    }

    public static void register(IEventBus bus) {
        CausalityDataComponents.REGISTRY.register(bus);
        CausalityConditionTypes.REGISTRY.register(bus);
        CausalityEffectTypes.REGISTRY.register(bus);
        CausalitySelectorTypes.REGISTRY.register(bus);
        CausalityCalendarSystems.REGISTRY.register(bus);
        CausalityRegionProviders.REGISTRY.register(bus);
        CausalityRegionProviders.SECT_REGISTRY.register(bus);
        CausalityNameFallbacks.REGISTRY.register(bus);
    }
}
