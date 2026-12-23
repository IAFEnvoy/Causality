package com.iafenvoy.causality.runtime.history;

import com.iafenvoy.causality.data.world.Geography;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

public record JournalEntry(String rule, long parent, String signal, String owner, long tick, String effects,
                    Map<String, Long> reads, Optional<String> objects, Optional<String> title, Optional<String> level,
                    Optional<Geography> geography, Optional<UUID> actor, Optional<Long> revision,
                    Optional<String> credit, Optional<Map<String, String>> views,
                    Map<String, Map<String, String>> variants) implements JournalRecord {
    public JournalEntry {
        reads = Map.copyOf(reads);
        views = views.map(Map::copyOf);
        variants = variants.entrySet().stream().collect(Collectors.toUnmodifiableMap(
                Map.Entry::getKey, e -> Map.copyOf(e.getValue())));
    }

    public static final Codec<JournalEntry> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("rule").forGetter(JournalEntry::rule),
            Codec.LONG.fieldOf("parent").forGetter(JournalEntry::parent),
            Codec.STRING.fieldOf("signal").forGetter(JournalEntry::signal),
            Codec.STRING.fieldOf("owner").forGetter(JournalEntry::owner),
            Codec.LONG.fieldOf("tick").forGetter(JournalEntry::tick),
            Codec.STRING.fieldOf("effects").forGetter(JournalEntry::effects),
            Codec.unboundedMap(Codec.STRING, Codec.LONG).fieldOf("reads").forGetter(JournalEntry::reads),
            Codec.STRING.optionalFieldOf("objects").forGetter(JournalEntry::objects),
            Codec.STRING.optionalFieldOf("title").forGetter(JournalEntry::title),
            Codec.STRING.optionalFieldOf("level").forGetter(JournalEntry::level),
            Geography.OPTIONAL.forGetter(JournalEntry::geography),
            UUIDUtil.STRING_CODEC.optionalFieldOf("actor").forGetter(JournalEntry::actor),
            Codec.LONG.optionalFieldOf("revision").forGetter(JournalEntry::revision),
            Codec.STRING.optionalFieldOf("credit").forGetter(JournalEntry::credit),
            Codec.unboundedMap(Codec.STRING, Codec.STRING).optionalFieldOf("views").forGetter(JournalEntry::views),
            Codec.unboundedMap(Codec.STRING, Codec.unboundedMap(Codec.STRING, Codec.STRING)).optionalFieldOf("variants", Map.of()).forGetter(JournalEntry::variants)
    ).apply(i, JournalEntry::new));
}
