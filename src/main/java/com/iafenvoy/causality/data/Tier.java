package com.iafenvoy.causality.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/** Period in logical ticks; quota counts ordered dispatches per server tick, not discarded cells. */
public record Tier(int interval, int budget) {
    public static final Codec<Tier> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.intRange(1, Integer.MAX_VALUE).fieldOf("interval").forGetter(Tier::interval),
            Codec.intRange(1, 1000000).fieldOf("budget").forGetter(Tier::budget)
    ).apply(i, Tier::new));
}
