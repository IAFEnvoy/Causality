package com.iafenvoy.causality.runtime;

import com.google.gson.JsonObject;
import com.iafenvoy.causality.config.CausalitySettings;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.nbt.CompoundTag;

import java.util.*;

/** Only future rules may change. Never reinterpret stored facts, calendar ticks or geography. */
public final class Compatibility {
    private Compatibility() {}
    private static final int STORAGE = 1, SEMANTICS = 1;
    private static final String KEY = "compatibility";
    // Explicit migration for the verified former empty built-in template, not arbitrary unsigned saves.
    private static final String EMPTY_V0 = "20387e1d803440cfad6c0d9e258c74c5591aa3e76e0a928da4af84e76b7162a4";

    public record Manifest(int storage, int semantics, String layout, Map<String, String> fields,
                           List<String> signals, String presentation) {
        static final Codec<Manifest> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.fieldOf("storage").forGetter(Manifest::storage),
                Codec.INT.fieldOf("semantics").forGetter(Manifest::semantics),
                Codec.STRING.fieldOf("layout").forGetter(Manifest::layout),
                Codec.unboundedMap(Codec.STRING, Codec.STRING).fieldOf("fields").forGetter(Manifest::fields),
                Codec.STRING.listOf().fieldOf("signals").forGetter(Manifest::signals),
                Codec.STRING.fieldOf("presentation").forGetter(Manifest::presentation)
        ).apply(i, Manifest::new));
    }

    static Manifest describe(JsonObject inputs, Map<String, Object> defaults, Set<String> signals) {
        JsonObject layout = new JsonObject(), display = new JsonObject();
        var profile = inputs.getAsJsonObject("profile");
        for (String key : List.of("identity", "calendar", "history")) if (profile.has(key)) layout.add(key, profile.get(key));
        if (profile.has("presentation")) display.add("presentation", profile.get("presentation"));
        if (inputs.has("calendar")) layout.add("calendarDefinition", inputs.get("calendar"));
        if (inputs.has("simulation")) {
            var simulation = inputs.getAsJsonObject("simulation");
            for (String key : List.of("provider", "region_chunks", "sect_type", "time_scale"))
                if (simulation.has(key)) layout.add(key, simulation.get(key));
        }
        Map<String,String> fields = new TreeMap<>();
        defaults.forEach((key, value) -> fields.put(key, value.getClass().getSimpleName()));
        if (inputs.has("objects")) inputs.getAsJsonObject("objects").entrySet().forEach(e ->
                fields.put("object/" + e.getKey(), Program.fingerprint(e.getValue().getAsJsonObject())));
        inputs.entrySet().forEach(e -> {
            if (e.getKey().contains(":") && e.getValue().isJsonObject()) {
                var event = e.getValue().getAsJsonObject();
                if (event.has("scope")) fields.put("scope/" + e.getKey(), Program.fingerprint(event.getAsJsonObject("scope")));
            }
        });
        return new Manifest(STORAGE, SEMANTICS, Program.fingerprint(layout), Map.copyOf(fields),
                signals.stream().sorted().toList(), Program.fingerprint(display));
    }

    static void bind(CompoundTag data, String id, Program plan, Collection<LedgerSnapshot.Scheduled> jobs) {
        String mode = CausalitySettings.SERVER.content.updatePolicy.getValue();
        if (!Set.of("compatible", "strict").contains(mode)) throw new IllegalStateException("Unknown content.updatePolicy: " + mode);
        Manifest next = plan.manifest();
        if (data.contains("profile")) {
            if (!id.equals(data.getStringOr("profile", ""))) throw mismatch(id, "different profile");
            String oldVersion = data.getStringOr("version", "");
            boolean changed = !oldVersion.equals(plan.version());
            if (changed && mode.equals("strict")) throw mismatch(id, "strict policy: " + oldVersion + " -> " + plan.version());
            if (data.contains(KEY)) {
                var prior = data.read(KEY, Manifest.CODEC).orElseThrow(() -> mismatch(id, "invalid manifest"));
                if (prior.storage != STORAGE || prior.semantics != SEMANTICS || !prior.layout.equals(next.layout))
                    throw mismatch(id, "storage, simulation, calendar or geography changed");
                for (var entry : prior.fields.entrySet())
                    if (!entry.getValue().equals(next.fields.get(entry.getKey()))) throw mismatch(id, entry.getKey());
                if (!new HashSet<>(next.signals).containsAll(prior.signals)) throw mismatch(id, "removed subscriptions");
                if (changed) for (var job : jobs) if (!plan.subscriptions().containsKey(job.signal()))
                    throw mismatch(id, "unresolved timer: " + job.signal());
            } else if (changed && !(id.equals("causality:default") && EMPTY_V0.equals(oldVersion)
                    && plan.subscriptions().isEmpty() && plan.history() == null && !plan.explicitCalendar()
                    && jobs.isEmpty() && data.getLongOr("serial", 0) == 0 && !data.contains("calendar")))
                throw mismatch(id, "no migration from " + oldVersion);
            if (changed) data.putString("previousVersion", oldVersion);
        }
        data.store(KEY, Manifest.CODEC, next);
        data.putString("profile", id);
        data.putString("version", plan.version());
    }

    private static IllegalStateException mismatch(String id, String detail) {
        return new IllegalStateException("Restore original datapack: " + id + " (" + detail + "). No history was regenerated.");
    }
}
