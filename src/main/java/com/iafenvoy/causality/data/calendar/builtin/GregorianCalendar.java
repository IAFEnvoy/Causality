package com.iafenvoy.causality.data.calendar.builtin;

import com.iafenvoy.causality.data.calendar.CalendarSystem;
import com.mojang.serialization.MapCodec;
import net.minecraft.util.ExtraCodecs;

import java.time.LocalDate;

/**
 * Proleptic Gregorian calendar. Reduce to a 400-year cycle before using LocalDate.
 */
public record GregorianCalendar(int ticksPerDay) implements CalendarSystem {
    public static final MapCodec<GregorianCalendar> CODEC = ExtraCodecs.POSITIVE_INT.optionalFieldOf("ticks_per_day", 24000).xmap(GregorianCalendar::new, GregorianCalendar::ticksPerDay);
    private static final LocalDate ZERO = LocalDate.of(0, 1, 1);
    private static final int CYCLE = 146097;

    public GregorianCalendar {
        if (ticksPerDay <= 0) throw new IllegalArgumentException("Invalid ticks per day");
    }

    @Override
    public MapCodec<GregorianCalendar> codec() {
        return CODEC;
    }

    @Override
    public Civil date(long day) {
        LocalDate local = ZERO.plusDays(Math.floorMod(day, CYCLE));
        return new Civil(Math.floorDiv(day, CYCLE) * 400 + local.getYear(), local.getMonthValue(), local.getDayOfMonth());
    }

    @Override
    public long day(Civil date) {
        long cycles = Math.floorDiv(date.year(), 400);
        long offset = LocalDate.of(Math.floorMod(date.year(), 400), date.month(), date.day()).toEpochDay() - ZERO.toEpochDay();
        if (cycles < 0) return Math.addExact(Math.multiplyExact(cycles + 1, CYCLE), offset - CYCLE);
        return Math.addExact(Math.multiplyExact(cycles, CYCLE), offset);
    }

    @Override
    public long monthIndex(Civil date) {
        return Math.addExact(Math.multiplyExact(date.year(), 12), date.month() - 1L);
    }

    private static Civil clamp(long year, int month, int day) {
        int length = LocalDate.of(Math.floorMod(year, 400), month, 1).lengthOfMonth();
        return new Civil(year, month, Math.min(day, length));
    }

    @Override
    public Civil plusMonths(Civil anchor, long months) {
        long index = Math.addExact(this.monthIndex(anchor), months);
        return clamp(Math.floorDiv(index, 12), Math.floorMod(index, 12) + 1, anchor.day());
    }

    @Override
    public Civil plusYears(Civil anchor, long years) {
        return clamp(Math.addExact(anchor.year(), years), anchor.month(), anchor.day());
    }
}
