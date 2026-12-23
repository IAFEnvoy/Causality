package com.iafenvoy.causalitytest.probe;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.data.ProfileDefinition;
import com.iafenvoy.causality.data.event.EventDefinition;
import com.iafenvoy.causality.registry.CausalityDatapackRegistries;
import com.iafenvoy.causality.registry.CausalityResourceKeys;
import com.iafenvoy.causality.runtime.engine.Program;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;

import java.util.stream.Stream;

final class TestProgram {
    static JsonObject profile(HolderLookup.Provider lookup) {
        ProfileDefinition value = CausalityDatapackRegistries.get(lookup, CausalityResourceKeys.PROFILE, Causality.id("default"));
        JsonObject json = ProfileDefinition.CODEC.encodeStart(lookup.createSerializationContext(JsonOps.INSTANCE), value).getOrThrow().getAsJsonObject();
        json.add("entries", new JsonArray());
        return json;
    }

    static Program compile(JsonObject profile, JsonObject event) {
        MappedRegistry<EventDefinition> events = new MappedRegistry<>(CausalityResourceKeys.EVENT, Lifecycle.stable());
        Identifier id = Identifier.parse(profile.getAsJsonArray("entries").get(0).getAsString());
        Registry.register(events, id, EventDefinition.CODEC.parse(JsonOps.INSTANCE, event).getOrThrow());
        HolderLookup.Provider lookup = HolderLookup.Provider.create(Stream.of(events.freeze()));
        RegistryOps<JsonElement> ops = lookup.createSerializationContext(JsonOps.INSTANCE);
        return Program.compile(ProfileDefinition.CODEC.parse(ops, profile).getOrThrow(), lookup);
    }
}
