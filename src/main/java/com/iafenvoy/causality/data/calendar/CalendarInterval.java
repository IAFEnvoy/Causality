package com.iafenvoy.causality.data.calendar;

import com.iafenvoy.causality.data.calendar.CalendarSystem.Civil;
import com.iafenvoy.causality.data.calendar.builtin.FixedCalendar;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The nth boundary is always evaluated from the original anchor, never the last clamped date.
 */
public record CalendarInterval(CalendarSystem system, long offset, long amount, Unit unit) {
    private static final Pattern DURATION = Pattern.compile("([1-9][0-9]{0,18})(t|d|mo|y)?");

    public CalendarInterval {
        if (amount <= 0) throw new IllegalArgumentException("Expected a positive interval");
    }

    public static CalendarInterval parse(CalendarSystem system, Epoch epoch, String text) {
        Matcher m = DURATION.matcher(text);
        if (!m.matches()) throw new IllegalArgumentException("Expected positive duration: 20t, 3d, 6mo, 1y");
        long count = Long.parseLong(m.group(1));
        long offset = epoch.offset(system);
        String suffix = m.group(2) == null ? "t" : m.group(2);
        if (suffix.equals("t")) return new CalendarInterval(system, offset, count, Unit.TICKS);
        if (!suffix.equals("d") && !(system instanceof FixedCalendar))
            return new CalendarInterval(system, offset, count, suffix.equals("mo") ? Unit.MONTHS : Unit.YEARS);
        long ticks = Math.multiplyExact(count, system.ticksPerDay());
        if (!suffix.equals("d")) {
            FixedCalendar fixed = (FixedCalendar) system;
            ticks = Math.multiplyExact(ticks, fixed.daysPerMonth());
            if (suffix.equals("y")) ticks = Math.multiplyExact(ticks, fixed.monthsPerYear());
        }
        return new CalendarInterval(system, offset, ticks, Unit.TICKS);
    }

    public String signal() {
        return "~every/" + this.amount + switch (this.unit) {
            case TICKS -> "";
            case MONTHS -> "mo";
            case YEARS -> "y";
        };
    }

    private Civil date(long tick) {
        return this.system.date(Math.addExact(Math.floorDiv(tick, this.system.ticksPerDay()), this.offset));
    }

    public long at(long anchor, long index) {
        long amount = Math.multiplyExact(this.amount, index);
        if (this.unit == Unit.TICKS) return Math.addExact(anchor, amount);
        Civil start = this.date(anchor);
        Civil target = this.unit == Unit.MONTHS ? this.system.plusMonths(start, amount) : this.system.plusYears(start, amount);
        long day = Math.subtractExact(this.system.day(target), this.offset);
        int ticks = this.system.ticksPerDay(), within = Math.floorMod(anchor, ticks);
        if (day < 0) return Math.addExact(Math.multiplyExact(day + 1, ticks), within - ticks);
        return Math.addExact(Math.multiplyExact(day, ticks), within);
    }

    public long delay(long anchor) {
        long delay = Math.subtractExact(this.at(anchor, 1), anchor);
        if (delay <= 0) throw new IllegalArgumentException("Non-increasing calendar interval");
        return delay;
    }

    /**
     * Greatest boundary index at or before tick, including negative prehistory.
     */
    public long index(long anchor, long tick) {
        if (this.unit == Unit.TICKS) return Math.floorDiv(Math.subtractExact(tick, anchor), this.amount);
        Civil start = this.date(anchor), end = this.date(tick);
        long units = this.unit == Unit.MONTHS ? Math.subtractExact(this.system.monthIndex(end), this.system.monthIndex(start)) : Math.subtractExact(end.year(), start.year());
        long index = Math.floorDiv(units, this.amount);
        return this.at(anchor, index) > tick ? Math.decrementExact(index) : index;
    }

    public long next(long tick) {
        long next = this.at(0, Math.incrementExact(this.index(0, tick)));
        if (next <= tick) throw new IllegalStateException("Non-increasing calendar boundary");
        return next;
    }

    public boolean matches(long tick) {
        return this.unit == Unit.TICKS ? tick % this.amount == 0 : this.at(0, this.index(0, tick)) == tick;
    }

    public enum Unit {TICKS, MONTHS, YEARS}
}
