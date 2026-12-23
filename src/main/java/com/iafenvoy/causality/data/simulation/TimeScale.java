package com.iafenvoy.causality.data.simulation;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.ExtraCodecs;

/**
 * Logical ticks per server tick. Only the remainder belongs to the ledger.
 */
public record TimeScale(int rate, int divisor) {
    public static final TimeScale DEFAULT = new TimeScale(1, 1);
    public static final Codec<TimeScale> CODEC = RecordCodecBuilder.create(i -> i.group(
            ExtraCodecs.POSITIVE_INT.optionalFieldOf("rate", 1).forGetter(TimeScale::rate),
            ExtraCodecs.POSITIVE_INT.optionalFieldOf("divisor", 1).forGetter(TimeScale::divisor)
    ).apply(i, TimeScale::new));

    public TimeScale {
        if (rate < 1 || divisor < 1) throw new IllegalArgumentException("Invalid time scale");
    }
}
