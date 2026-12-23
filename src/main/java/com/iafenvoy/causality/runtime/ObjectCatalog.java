package com.iafenvoy.causality.runtime;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.iafenvoy.causality.WorldCalendar;
import com.iafenvoy.causality.calendar.CalendarInterval;
import com.iafenvoy.causality.data.*;
import com.iafenvoy.saturn.data.naming.*;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

import static com.iafenvoy.causality.data.DefinitionFields.*;

/**
 * Only explicitly referenced object types and pools participate in the profile fingerprint.
 */
public record ObjectCatalog(Map<String, Type> types, Map<Identifier, CompiledNamePool> pools,
                            CompiledNamePool eraPool, Naming naming, String language) {
    record Title(Identifier pool, List<LocalizedName> patterns) {
        static final Codec<Title> CODEC = RecordCodecBuilder.create(i -> i.group(
                Identifier.CODEC.fieldOf("pool").forGetter(Title::pool),
                LocalizedName.CODEC.listOf(1, 128).optionalFieldOf("patterns", List.of(new LocalizedName(Map.of("en_us", "{stem}")))).forGetter(Title::patterns)
        ).apply(i, Title::new));
    }

    public record Growth(CalendarInterval interval, int amount, Integer threshold, String signal) {
    }

    public record Type(String id, CompiledNamePool names, Map<String, Integer> facts, Map<String, Growth> growth, int limit,
                       List<String> regions) {
    }

    static ObjectCatalog load(ProfileDefinition profile, JsonObject inputs, RegistryOps<JsonElement> ops, WorldCalendar calendar) {
        TreeMap<String, Type> types = new TreeMap<>();
        TreeMap<Identifier, CompiledNamePool> pools = new TreeMap<>();
        boolean usesNames = calendar.reform().isPresent() || !profile.namePools().orElse(List.of()).isEmpty();
        NameTranslations translations = usesNames ? NameTranslations.read(ServerLifecycleHooks.getCurrentServer().getResourceManager()) : NameTranslations.EMPTY_VOCABULARY;
        if (usesNames) inputs.addProperty("naming_algorithm", Naming.ALGORITHM_VERSION);
        CompiledNamePool eraPool = profile.calendar().flatMap(c -> c.value().reform()).map(r -> r.names().value()
                .compile(r.names().unwrapKey().orElseThrow().identifier(), translations).getOrThrow()).orElse(null);
        JsonObject poolDefs = new JsonObject();
        if (profile.namePools().isPresent()) inputs.add("name_pools", poolDefs);
        for (var ref : profile.namePools().orElse(List.of())) {
            String id = ref.getRegisteredName();
            if (poolDefs.has(id)) throw new IllegalArgumentException("Duplicate " + id);
            NamePool pool = ref.value();
            poolDefs.add(id, Program.encode(ops, NamePool.CODEC, pool));
            var key = ref.unwrapKey().orElseThrow().identifier();
            pools.put(key, pool.compile(key, translations).getOrThrow());
        }
        JsonObject defs = new JsonObject();
        if (profile.objects().isPresent()) inputs.add("objects", defs);
        for (var ref : profile.objects().orElse(List.of())) {
            String id = ref.getRegisteredName();
            if (defs.has(id)) throw new IllegalArgumentException("Duplicate " + id);
            ObjectDefinition def = ref.value();
            defs.add(id, Program.encode(ops, ObjectDefinition.CODEC, def));
            CompiledNamePool names = pools.get(def.names().unwrapKey().orElseThrow().identifier());
            if (names == null) throw new IllegalArgumentException("Declare name pool for " + id);
            Map<String, Integer> facts = def.facts();
            facts.keySet().forEach(DefinitionFields::local);
            TreeMap<String, Growth> growth = new TreeMap<>();
            for (Map.Entry<String, List<JsonElement>> e : def.growth().entrySet()) {
                List<JsonElement> pair = e.getValue();
                if ((pair.size() != 2 && pair.size() != 4) || !facts.containsKey(e.getKey()))
                    throw new IllegalArgumentException("Unknown growth stat: " + e.getKey());
                int amount = integer(pair.get(1), Integer.MIN_VALUE, Integer.MAX_VALUE);
                if (amount == 0) throw new IllegalArgumentException("Zero growth");
                growth.put(e.getKey(), new Growth(calendar.interval(pair.get(0)), amount, pair.size() == 4
                        ? integer(pair.get(2), Integer.MIN_VALUE, Integer.MAX_VALUE) : null,
                        pair.size() == 4 ? signal(pair.get(3)) : null));
            }
            types.put(id, new Type(id, names, facts, Map.copyOf(growth), def.limit(),
                    def.regions().isEmpty() ? List.of("world") : def.regions()));
        }
        return new ObjectCatalog(Map.copyOf(types), Map.copyOf(pools), eraPool, new Naming(translations), profile.nameLanguage());
    }

    Type type(String id) {
        if (!this.types.containsKey(id))
            throw new IllegalArgumentException("Unknown object type: " + id);
        return this.types.get(id);
    }

    static String stat(Type type, String key) {
        if (!type.facts.containsKey(key))
            throw new IllegalArgumentException("Unknown object stat: " + key);
        return key;
    }

}
