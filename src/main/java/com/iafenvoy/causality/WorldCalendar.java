package com.iafenvoy.causality;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import com.iafenvoy.causality.calendar.CalendarInterval;
import com.iafenvoy.causality.calendar.CalendarSystem;
import com.iafenvoy.causality.calendar.Epoch;
import com.iafenvoy.causality.calendar.EraReform;
import com.iafenvoy.causality.calendar.FixedCalendar;
import com.iafenvoy.saturn.data.naming.NamePool;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.iafenvoy.causality.data.DefinitionFields.local;

/** Civil view of absolute logical ticks. The epoch is tick zero, independent of simulation speed. */
public record WorldCalendar(CalendarSystem system, Epoch epoch, List<Era> eras,
                            Optional<EraReform<NamePool>> reform, List<Change> changes) {
    public record Change(long tick, long source, Era era, HistoricalName generated) {
    }

    public record Era(String id, String name, long startYear) {
        public static final Codec<Era> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("id").forGetter(Era::id),
                Codec.STRING.fieldOf("name").forGetter(Era::name),
                Codec.LONG.fieldOf("start_year").forGetter(Era::startYear)
        ).apply(i, Era::new));
    }

    // Dynamic changes are stored separately, keyed by absolute tick and event sequence.
    public static final Codec<WorldCalendar> BASE_CODEC = RecordCodecBuilder.create(i -> i.group(
            CalendarSystem.CODEC.optionalFieldOf("system", FixedCalendar.DEFAULT).forGetter(WorldCalendar::system),
            Epoch.CODEC.optionalFieldOf("epoch", Epoch.DEFAULT).forGetter(WorldCalendar::epoch),
            Era.CODEC.listOf().optionalFieldOf("eras", List.of()).forGetter(WorldCalendar::eras),
            EraReform.codec(NamePool.CODEC).optionalFieldOf("reform").forGetter(WorldCalendar::reform)
    ).apply(i, (system, epoch, eras, reform) -> new WorldCalendar(system, epoch, eras, reform, List.of())));

    public static final WorldCalendar DEFAULT = new WorldCalendar(FixedCalendar.DEFAULT, Epoch.DEFAULT, List.of(), Optional.empty(), List.of());

    public WorldCalendar {
        if (system.ticksPerDay() <= 0) throw new IllegalArgumentException("Invalid day length");
        epoch.offset(system);
        eras = List.copyOf(eras);
        changes = List.copyOf(changes);
        Set<String> ids = new HashSet<>();
        long previous = Long.MIN_VALUE;
        for (Era era : eras) {
            if (!ids.add(local(era.id)) || era.startYear <= previous || era.name.isBlank() || era.name.length() > 24)
                throw new IllegalArgumentException("Expected unique era IDs, short names and increasing start years: " + era);
            previous = era.startYear;
        }
    }

    public int ticksPerDay() {
        return this.system.ticksPerDay();
    }

    /** Length of the first year from T0, not a constant for variable calendars. */
    public long ticksPerYear() {
        return this.duration("1y");
    }

    public CalendarInterval interval(String text) {
        return CalendarInterval.parse(this.system, this.epoch, text);
    }

    public CalendarInterval interval(JsonElement e) {
        if (!(e instanceof JsonPrimitive value)) throw new IllegalArgumentException("Expected duration");
        return this.interval(value.getAsString());
    }

    public long duration(String text) {
        return this.duration(0, text);
    }

    public long duration(long anchor, String text) {
        return this.interval(text).delay(anchor);
    }

    public long before(String text) {
        long distance = Math.negateExact(this.interval(text).at(0, -1));
        if (distance <= 0) throw new IllegalArgumentException("Invalid prehistory interval");
        return distance;
    }

    private Era eraAt(long year) {
        int lo = 0, hi = this.eras.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (this.eras.get(mid).startYear <= year) lo = mid + 1;
            else hi = mid;
        }
        return lo == 0 ? null : this.eras.get(lo - 1);
    }

    public record Date(long year, int month, int day, int tickOfDay, Era era) {
        public Date(long year, int month, int day, int tickOfDay) {
            this(year, month, day, tickOfDay, null);
        }

        public long eraYear() {
            if (this.era == null) return this.year < 0 ? this.year : Math.incrementExact(this.year);
            return Math.addExact(this.year, 1L - this.era.startYear);
        }

        public String toString() {
            if (this.era == null) {
                String label = this.year < 0 ? "初始前" + Long.toString(this.year).substring(1)
                        : this.year == 0 ? "初始元" : "初始" + this.eraYear();
                return label + "年" + this.month + "月" + this.day + "日";
            }
            return this.era.name + (this.eraYear() == 1 ? "元" : Long.toString(this.eraYear())) + "年" + this.month + "月" + this.day + "日";
        }
    }

    public WorldCalendar withChanges(List<Change> entries) {
        return new WorldCalendar(this.system, this.epoch, this.eras, this.reform, entries);
    }

    public Change latest(long tick, long serial) {
        int lo = 0, hi = this.changes.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            var c = this.changes.get(mid);
            if (c.tick < tick || c.tick == tick && c.source <= serial) lo = mid + 1;
            else hi = mid;
        }
        return lo == 0 ? null : this.changes.get(lo - 1);
    }

    /**
     * Future event-driven era names cannot be predicted before settlement.
     */
    public String targetLabel(long tick) {
        Date date = this.at(tick);
        return this.reform.isEmpty() ? date.toString() : "≈" + date;
    }

    public String eraLabel(long tick, long serial, String language) {
        Era era = this.at(tick, serial).era();
        if (era == null) return "初始";
        Change change = this.latest(tick, serial);
        return language != null && change != null && change.era == era ? change.generated.frozen().localized(language) : era.name;
    }

    public String label(long tick, long serial, String language) {
        Date date = this.at(tick, serial);
        if (date.era == null || language == null) return date.toString();
        return this.eraLabel(tick, serial, language) + date.toString().substring(date.era.name.length());
    }

    public Date at(long tick) {
        return this.at(tick, Long.MAX_VALUE);
    }

    public Date at(long tick, long serial) {
        int length = this.ticksPerDay();
        long day = Math.addExact(Math.floorDiv(tick, length), this.epoch.offset(this.system));
        CalendarSystem.Civil date = this.system.date(day);
        Era era = this.eraAt(date.year());
        Change change = this.latest(tick, serial);
        if (change != null && (era == null || change.era.startYear >= era.startYear)) era = change.era;
        return new Date(date.year(), date.month(), date.day(), Math.floorMod(tick, length), era);
    }
}
