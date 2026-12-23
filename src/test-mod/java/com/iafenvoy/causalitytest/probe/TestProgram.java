package com.iafenvoy.causalitytest.probe;

import com.google.gson.JsonObject;
import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.data.EventDefinition;
import com.iafenvoy.causality.data.ProfileDefinition;
import com.iafenvoy.causality.registry.CausalityDatapackRegistries;
import com.iafenvoy.causality.registry.CausalityResourceKeys;
import com.iafenvoy.causality.runtime.Program;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;

import java.util.stream.Stream;

final class TestProgram {
    static JsonObject profile(HolderLookup.Provider lookup) {
        var value = CausalityDatapackRegistries.get(lookup, CausalityResourceKeys.PROFILE, Causality.id("default"));
        var json = ProfileDefinition.CODEC.encodeStart(lookup.createSerializationContext(JsonOps.INSTANCE), value).getOrThrow().getAsJsonObject();
        json.add("entries", new com.google.gson.JsonArray());
        return json;
    }

    static Program compile(JsonObject profile, JsonObject event) {
        var events = new MappedRegistry<>(CausalityResourceKeys.EVENT, Lifecycle.stable());
        var id = Identifier.parse(profile.getAsJsonArray("entries").get(0).getAsString());
        Registry.register(events, id, EventDefinition.CODEC.parse(JsonOps.INSTANCE, event).getOrThrow());
        var lookup = HolderLookup.Provider.create(Stream.of(events.freeze()));
        var ops = lookup.createSerializationContext(JsonOps.INSTANCE);
        return Program.compile(ProfileDefinition.CODEC.parse(ops, profile).getOrThrow(), lookup);
    }
}
