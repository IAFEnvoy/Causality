package com.iafenvoy.causality.runtime.storage;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.HashMap;
import java.util.Map;

/** Separate scalar kinds so NBT bytes cannot turn flags into integers on load. */
public final class FactStore {
    private final Map<String, Boolean> flags;
    private final Map<String, Integer> numbers;
    private final Map<String, String> texts;
    private final Map<String, Long> sources;

    public static final Codec<FactStore> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.unboundedMap(Codec.STRING, Codec.BOOL).fieldOf("flags").forGetter(f -> f.flags),
            Codec.unboundedMap(Codec.STRING, Codec.INT).fieldOf("numbers").forGetter(f -> f.numbers),
            Codec.unboundedMap(Codec.STRING, Codec.STRING).fieldOf("texts").forGetter(f -> f.texts),
            Codec.unboundedMap(Codec.STRING, Codec.LONG).fieldOf("sources").forGetter(f -> f.sources)
    ).apply(i, FactStore::new));

    public FactStore() {
        this(Map.of(), Map.of(), Map.of(), Map.of());
    }

    private FactStore(Map<String, Boolean> flags, Map<String, Integer> numbers,
                      Map<String, String> texts, Map<String, Long> sources) {
        this.flags = new HashMap<>(flags);
        this.numbers = new HashMap<>(numbers);
        this.texts = new HashMap<>(texts);
        this.sources = new HashMap<>(sources);
    }

    public Object read(String key) {
        if (key.endsWith("@")) return this.sources.getOrDefault(key, 0L);
        if (this.flags.containsKey(key)) return this.flags.get(key);
        if (this.numbers.containsKey(key)) return this.numbers.get(key);
        return this.texts.get(key);
    }

    public void write(String key, Object value) {
        switch (value) {
            case Boolean b -> this.flags.put(key, b);
            case Integer n -> this.numbers.put(key, n);
            case String s -> this.texts.put(key, s);
            case Long id -> this.sources.put(key, id);
            default -> throw new IllegalArgumentException("Unsupported fact " + key);
        }
    }
}
