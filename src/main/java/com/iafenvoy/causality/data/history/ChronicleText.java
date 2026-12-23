package com.iafenvoy.causality.data.history;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.Map;

public sealed interface ChronicleText {
    Codec<String> PASSAGE = Codec.string(1, 240).validate(text -> !text.isBlank() && text.split("\\{name}", -1).length <= 5
            ? DataResult.success(text) : DataResult.error(() -> "Invalid chronicle passage"));
    Codec<ChronicleText> CODEC = Codec.either(PASSAGE, Views.CODEC).xmap(value -> value.map(Primary::new, view -> view),
            text -> text instanceof Primary(String text1) ? Either.left(text1)
                    : Either.right((Views) text));

    Map<String, String> resolve(Almanac history);

    record Primary(String text) implements ChronicleText {
        @Override
        public Map<String, String> resolve(Almanac history) { return Map.of(history.primary(), this.text); }
    }

    record Views(Map<String, String> views) implements ChronicleText {
        private static final Codec<Views> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.unboundedMap(Codec.STRING, PASSAGE).validate(views -> views.isEmpty()
                        ? DataResult.error(() -> "Expected at least one chronicle view") : DataResult.success(views))
                        .fieldOf("views").forGetter(Views::views)
        ).apply(i, Views::new));

        @Override
        public Map<String, String> resolve(Almanac history) {
            for (String key : this.views.keySet())
                if (!history.authors().containsKey(key)) throw new IllegalArgumentException("Unknown chronicle author: " + key);
            return Map.copyOf(this.views);
        }
    }
}
