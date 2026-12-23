package com.iafenvoy.causality.data.calendar.builtin;

import com.iafenvoy.causality.data.calendar.CalendarSystem;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.ExtraCodecs;

public record FixedCalendar(int ticksPerDay, int daysPerMonth, int monthsPerYear) implements CalendarSystem {
    public static final FixedCalendar DEFAULT = new FixedCalendar(24000, 30, 12);
    public static final MapCodec<FixedCalendar> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            ExtraCodecs.POSITIVE_INT.optionalFieldOf("ticks_per_day", 24000).forGetter(FixedCalendar::ticksPerDay),
            ExtraCodecs.POSITIVE_INT.optionalFieldOf("days_per_month", 30).forGetter(FixedCalendar::daysPerMonth),
            ExtraCodecs.POSITIVE_INT.optionalFieldOf("months_per_year", 12).forGetter(FixedCalendar::monthsPerYear)
    ).apply(i, FixedCalendar::new));

    public FixedCalendar {
        if (ticksPerDay <= 0 || daysPerMonth <= 0 || monthsPerYear <= 0)
            throw new IllegalArgumentException("Invalid fixed calendar");
        Math.multiplyExact((long) ticksPerDay * daysPerMonth, monthsPerYear);
    }

    @Override
    public MapCodec<FixedCalendar> codec() {
        return CODEC;
    }

    @Override
    public Civil date(long day) {
        long month = Math.floorDiv(day, this.daysPerMonth);
        return new Civil(Math.floorDiv(month, this.monthsPerYear), Math.floorMod(month, this.monthsPerYear) + 1, Math.floorMod(day, this.daysPerMonth) + 1);
    }

    @Override
    public long day(Civil date) {
        if (date.month() < 1 || date.month() > this.monthsPerYear || date.day() < 1 || date.day() > this.daysPerMonth)
            throw new IllegalArgumentException("Invalid date: " + date);
        return compose(this.monthIndex(date), this.daysPerMonth, date.day() - 1);
    }

    @Override
    public long monthIndex(Civil date) {
        return compose(date.year(), this.monthsPerYear, date.month() - 1);
    }

    // A negative period may start below Long.MIN_VALUE while the requested day still fits.
    private static long compose(long period, int length, int offset) {
        if (period < 0) return Math.addExact(Math.multiplyExact(period + 1, length), offset - length);
        return Math.addExact(Math.multiplyExact(period, length), offset);
    }

    @Override
    public Civil plusMonths(Civil anchor, long months) {
        long index = Math.addExact(this.monthIndex(anchor), months);
        return new Civil(Math.floorDiv(index, this.monthsPerYear), Math.floorMod(index, this.monthsPerYear) + 1, anchor.day());
    }

    @Override
    public Civil plusYears(Civil anchor, long years) {
        return new Civil(Math.addExact(anchor.year(), years), anchor.month(), anchor.day());
    }
}
