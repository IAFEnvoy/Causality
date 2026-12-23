package com.iafenvoy.causality.data.calendar;

import com.iafenvoy.causality.registry.CausalityRegistries;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

import java.util.function.Function;

/**
 * Immutable civil arithmetic. Day and month zero start at year 0, month 1, day 1.
 */
public interface CalendarSystem {
    Codec<CalendarSystem> CODEC = CausalityRegistries.CALENDAR_SYSTEM.byNameCodec().dispatch("type", CalendarSystem::codec, Function.identity());

    MapCodec<? extends CalendarSystem> codec();

    int ticksPerDay();

    Civil date(long day);

    long day(Civil date);

    long monthIndex(Civil date);

    Civil plusMonths(Civil anchor, long months);

    Civil plusYears(Civil anchor, long years);

    record Civil(long year, int month, int day) {
    }
}
