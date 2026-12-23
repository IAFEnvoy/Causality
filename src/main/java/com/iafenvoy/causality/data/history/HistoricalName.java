package com.iafenvoy.causality.data.history;

import com.iafenvoy.saturn.data.naming.LocalizedName;
import com.iafenvoy.saturn.data.naming.Naming;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * Rebuild reservations from the selection, never re-render old history from current resources.
 */
public record HistoricalName(Naming.Name selected, LocalizedName frozen) {
    public static final Codec<HistoricalName> CODEC = RecordCodecBuilder.create(i -> i.group(
            Naming.Name.CODEC.fieldOf("selected").forGetter(HistoricalName::selected),
            LocalizedName.CODEC.fieldOf("frozen").forGetter(HistoricalName::frozen)
    ).apply(i, HistoricalName::new));
}
