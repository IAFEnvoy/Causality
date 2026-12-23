package com.iafenvoy.causality.registry;

import com.iafenvoy.causality.data.ProfileDefinition;
import com.iafenvoy.causality.data.calendar.CalendarDefinition;
import com.iafenvoy.causality.data.event.EventDefinition;
import com.iafenvoy.causality.data.history.HistoryDefinition;
import com.iafenvoy.causality.data.simulation.SimulationDefinition;
import com.iafenvoy.causality.data.world.ObjectDefinition;
import com.iafenvoy.saturn.registry.SaturnDatapackRegistries;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.DataPackRegistryEvent;

@EventBusSubscriber
public final class CausalityDatapackRegistries {
    @SubscribeEvent
    public static void register(DataPackRegistryEvent.NewRegistry event) {
        event.dataPackRegistry(CausalityResourceKeys.PROFILE, ProfileDefinition.CODEC);
        event.dataPackRegistry(CausalityResourceKeys.EVENT, EventDefinition.CODEC);
        event.dataPackRegistry(CausalityResourceKeys.SIMULATION, SimulationDefinition.CODEC);
        event.dataPackRegistry(CausalityResourceKeys.OBJECT, ObjectDefinition.CODEC);
        event.dataPackRegistry(CausalityResourceKeys.CALENDAR, CalendarDefinition.CODEC);
        event.dataPackRegistry(CausalityResourceKeys.HISTORY, HistoryDefinition.CODEC);
    }

    public static <T> T get(HolderLookup.Provider lookup, ResourceKey<Registry<T>> key, Identifier id) {
        return SaturnDatapackRegistries.get(lookup, key, id).orElseThrow(() -> new IllegalArgumentException("Missing " + key + " entry " + id));
    }
}
