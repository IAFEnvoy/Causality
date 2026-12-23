package com.iafenvoy.causality.data.simulation;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.ExtraCodecs;

/**
 * Period in logical ticks; quota counts ordered dispatches per server tick, not discarded cells.
 */
public record Tier(int interval, int budget) {
    public static final Codec<Tier> CODEC = RecordCodecBuilder.create(i -> i.group(
            ExtraCodecs.POSITIVE_INT.fieldOf("interval").forGetter(Tier::interval),
            Codec.intRange(1, 1000000).fieldOf("budget").forGetter(Tier::budget)
    ).apply(i, Tier::new));
}
