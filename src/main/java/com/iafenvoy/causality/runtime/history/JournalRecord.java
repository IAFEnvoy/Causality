package com.iafenvoy.causality.runtime.history;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.Map;
import java.util.function.Function;

public sealed interface JournalRecord permits JournalEntry, JournalRecord.Chapter {
    Codec<JournalRecord> CODEC = Codec.either(JournalEntry.CODEC, Chapter.CODEC).xmap(
            either -> either.map(Function.identity(), Function.identity()),
            record -> switch (record) {
                case JournalEntry entry -> Either.left(entry);
                case Chapter chapter -> Either.right(chapter);
            });

    long tick();

    record Chapter(String chapter, String text, long tick, Map<String, String> views) implements JournalRecord {
        static final Codec<Chapter> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("chapter").forGetter(Chapter::chapter),
                Codec.STRING.fieldOf("text").forGetter(Chapter::text),
                Codec.LONG.fieldOf("tick").forGetter(Chapter::tick),
                Codec.unboundedMap(Codec.STRING, Codec.STRING).fieldOf("views").forGetter(Chapter::views)
        ).apply(i, Chapter::new));

        public Chapter {
            views = Map.copyOf(views);
        }
    }
}
