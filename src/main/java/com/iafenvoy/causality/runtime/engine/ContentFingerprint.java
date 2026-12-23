package com.iafenvoy.causality.runtime.engine;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.RegistryOps;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/**
 * Canonical serialization boundary for content identity and compatibility manifests.
 */
final class ContentFingerprint {
    private final RegistryOps<JsonElement> ops;
    private final JsonObject inputs = new JsonObject();

    ContentFingerprint(HolderLookup.Provider lookup) {
        this.ops = lookup.createSerializationContext(JsonOps.INSTANCE);
    }

    <T> void add(String key, Codec<T> codec, T definition) {
        put(this.inputs, key, this.encode(codec, definition));
    }

    void section(String key) {
        put(this.inputs, key, new JsonObject());
    }

    <T> void add(String section, String key, Codec<T> codec, T definition) {
        put(this.inputs.getAsJsonObject(section), key, this.encode(codec, definition));
    }

    private <T> JsonElement encode(Codec<T> codec, T value) {
        return codec.encodeStart(this.ops, value).getOrThrow(IllegalArgumentException::new);
    }

    private static void put(JsonObject section, String key, JsonElement value) {
        if (section.has(key)) throw new IllegalArgumentException("Duplicate " + key);
        section.add(key, value);
    }

    String version() {
        return fingerprint(this.inputs);
    }

    Compatibility.Manifest manifest(Map<String, Object> defaults, Set<String> signals) {
        JsonObject layout = new JsonObject(), display = new JsonObject();
        JsonObject profile = this.inputs.getAsJsonObject("profile");
        for (String key : List.of("identity", "calendar", "history"))
            if (profile.has(key)) layout.add(key, profile.get(key));
        if (profile.has("presentation")) display.add("presentation", profile.get("presentation"));
        if (this.inputs.has("calendar")) layout.add("calendarDefinition", this.inputs.get("calendar"));
        if (this.inputs.has("simulation")) {
            JsonObject simulation = this.inputs.getAsJsonObject("simulation");
            for (String key : List.of("provider", "region_chunks", "sect_type", "time_scale"))
                if (simulation.has(key)) layout.add(key, simulation.get(key));
        }
        Map<String, String> fields = new TreeMap<>();
        defaults.forEach((key, value) -> fields.put(key, value.getClass().getSimpleName()));
        if (this.inputs.has("objects")) this.inputs.getAsJsonObject("objects").entrySet().forEach(e ->
                fields.put("object/" + e.getKey(), fingerprint(e.getValue().getAsJsonObject())));
        this.inputs.entrySet().forEach(e -> {
            if (e.getKey().contains(":") && e.getValue().isJsonObject()) {
                JsonObject event = e.getValue().getAsJsonObject();
                if (event.has("scope"))
                    fields.put("scope/" + e.getKey(), fingerprint(event.getAsJsonObject("scope")));
            }
        });
        return new Compatibility.Manifest(Compatibility.STORAGE, Compatibility.SEMANTICS, fingerprint(layout), Map.copyOf(fields), signals.stream().sorted().toList(), fingerprint(display));
    }

    private static String fingerprint(JsonObject inputs) {
        try {
            byte[] bytes = canonical(inputs).toString().getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static JsonElement canonical(JsonElement value) {
        if (value instanceof JsonObject object) {
            JsonObject sorted = new JsonObject();
            new TreeSet<>(object.keySet()).forEach(k -> sorted.add(k, canonical(object.get(k))));
            return sorted;
        }
        if (value instanceof JsonArray input) {
            JsonArray array = new JsonArray();
            input.forEach(item -> array.add(canonical(item)));
            return array;
        }
        return value;
    }
}
