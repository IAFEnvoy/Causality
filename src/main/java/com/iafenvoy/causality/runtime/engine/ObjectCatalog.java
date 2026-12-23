package com.iafenvoy.causality.runtime.engine;

import com.iafenvoy.causality.data.DefinitionFields;
import com.iafenvoy.causality.data.ProfileDefinition;
import com.iafenvoy.causality.data.calendar.CalendarInterval;
import com.iafenvoy.causality.data.calendar.WorldCalendar;
import com.iafenvoy.causality.data.world.ObjectDefinition;
import com.iafenvoy.saturn.data.naming.*;
import com.mojang.serialization.Codec;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Only explicitly referenced object types and pools participate in the profile fingerprint.
 */
public record ObjectCatalog(Map<String, Type> types, Map<Identifier, CompiledNamePool> pools,
                            CompiledNamePool eraPool, Naming naming, String language) {
    public record Growth(CalendarInterval interval, int amount, Integer threshold, String signal) {
    }

    public record Type(String id, CompiledNamePool names, Map<String, Integer> facts, Map<String, Growth> growth,
                       int limit,
                       List<String> regions) {
    }

    static ObjectCatalog load(ProfileDefinition profile, ContentFingerprint inputs, WorldCalendar calendar) {
        TreeMap<String, Type> types = new TreeMap<>();
        TreeMap<Identifier, CompiledNamePool> pools = new TreeMap<>();
        boolean usesNames = calendar.reform().isPresent() || !profile.namePools().orElse(List.of()).isEmpty();
        NameTranslations translations = usesNames ? NameTranslations.read(ServerLifecycleHooks.getCurrentServer().getResourceManager()) : NameTranslations.EMPTY_VOCABULARY;
        if (usesNames) inputs.add("naming_algorithm", Codec.INT, Naming.ALGORITHM_VERSION);
        CompiledNamePool eraPool = profile.calendar().flatMap(c -> c.value().reform()).map(r -> r.names().value()
                .compile(r.names().unwrapKey().orElseThrow().identifier(), translations).getOrThrow()).orElse(null);
        if (profile.namePools().isPresent()) inputs.section("name_pools");
        for (Holder<NamePool> ref : profile.namePools().orElse(List.of())) {
            String id = ref.getRegisteredName();
            NamePool pool = ref.value();
            inputs.add("name_pools", id, NamePool.CODEC, pool);
            Identifier key = ref.unwrapKey().orElseThrow().identifier();
            pools.put(key, pool.compile(key, translations).getOrThrow());
        }
        if (profile.objects().isPresent()) inputs.section("objects");
        for (Holder<ObjectDefinition> ref : profile.objects().orElse(List.of())) {
            String id = ref.getRegisteredName();
            ObjectDefinition def = ref.value();
            inputs.add("objects", id, ObjectDefinition.CODEC, def);
            CompiledNamePool names = pools.get(def.names().unwrapKey().orElseThrow().identifier());
            if (names == null) throw new IllegalArgumentException("Declare name pool for " + id);
            Map<String, Integer> facts = def.facts();
            facts.keySet().forEach(DefinitionFields::local);
            TreeMap<String, Growth> growth = new TreeMap<>();
            for (Map.Entry<String, ObjectDefinition.GrowthRule> e : def.growth().entrySet()) {
                if (!facts.containsKey(e.getKey())) throw new IllegalArgumentException("Unknown growth stat: " + e.getKey());
                ObjectDefinition.GrowthRule rule = e.getValue();
                growth.put(e.getKey(), new Growth(calendar.interval(rule.every()), rule.amount(),
                        rule.threshold().orElse(null), rule.signal().map(Identifier::toString).orElse(null)));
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
