package com.iafenvoy.causality.data.calendar;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.ExtraCodecs;

/**
 * Datapacks reference a holder; the ledger embeds the resolved pool.
 */
public record EraReform<T>(int minYears, T names) {
    public static <T> Codec<EraReform<T>> codec(Codec<T> names) {
        return RecordCodecBuilder.create(i -> i.group(
                ExtraCodecs.POSITIVE_INT.optionalFieldOf("min_years", 3000).forGetter(EraReform::minYears),
                names.fieldOf("names").forGetter(EraReform::names)
        ).apply(i, EraReform::new));
    }
}
