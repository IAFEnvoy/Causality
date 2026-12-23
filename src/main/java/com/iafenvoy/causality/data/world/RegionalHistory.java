package com.iafenvoy.causality.data.world;

import com.iafenvoy.causality.data.calendar.CalendarInterval;
import com.iafenvoy.causality.data.calendar.WorldCalendar;
import com.iafenvoy.causality.data.simulation.RegionalPolicy;
import com.iafenvoy.causality.util.SeededDraw;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;

import java.util.*;

/**
 * A sealed local supplement, never inserted retroactively into the authoritative event journal.
 */
public record RegionalHistory(long discovered, List<Entry> entries, List<RegionalEntity> entities) {
    public RegionalHistory(long discovered, List<Entry> entries) {
        this(discovered, entries, List.of());
    }

    public RegionalHistory {
        entries = List.copyOf(entries);
        entities = List.copyOf(entities);
        Map<String, RegionalEntity> prior = new HashMap<>();
        for (RegionalEntity entity : entities) {
            RegionalEntity parent = entity.predecessor().map(prior::get).orElse(null);
            if (entity.ended() > discovered || prior.containsKey(entity.id()) ||
                    entity.predecessor().isPresent() && (parent == null || parent.ended() > entity.born()))
                throw new IllegalArgumentException("Invalid sealed entity lineage: " + entity.id());
            prior.put(entity.id(), entity);
        }
    }

    public Optional<RegionalEntity> entity(String id) {
        return this.entities.stream().filter(e -> e.id().equals(id)).findFirst();
    }

    public List<RegionalEntity> entities(String kind) {
        return this.entities.stream().filter(e -> e.kind().equals(kind)).toList();
    }

    public List<RegionalEntity> successors(String id) {
        return this.entities.stream().filter(e -> e.predecessor().filter(id::equals).isPresent()).toList();
    }

    public List<Entry> between(long from, long to) {
        return this.entries.stream().filter(e -> e.tick() >= from && e.tick() <= to).toList();
    }

    public record Entry(long tick, long cause, String text) {
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("tick").forGetter(Entry::tick), Codec.LONG.fieldOf("cause").forGetter(Entry::cause),
                Codec.STRING.fieldOf("text").forGetter(Entry::text)
        ).apply(i, Entry::new));
    }

    public record Milestone(long tick, long source, Identifier signal) {
        public static final Codec<Milestone> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("tick").forGetter(Milestone::tick), Codec.LONG.fieldOf("source").forGetter(Milestone::source),
                Identifier.CODEC.fieldOf("signal").forGetter(Milestone::signal)
        ).apply(i, Milestone::new));
    }

    public static final Codec<RegionalHistory> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.LONG.fieldOf("discovered").forGetter(RegionalHistory::discovered),
            Entry.CODEC.listOf().fieldOf("entries").forGetter(RegionalHistory::entries),
            RegionalEntity.CODEC.listOf().optionalFieldOf("entities", List.of()).forGetter(RegionalHistory::entities)
    ).apply(i, RegionalHistory::new));

    public static RegionalHistory compile(RegionalPolicy policy, WorldCalendar calendar, String key, long seed,
                                          long start, long now, List<Milestone> milestones) {
        if (now < start) throw new IllegalArgumentException("Discovery precedes regional start");
        Objects.requireNonNull(key);
        // Caller order cannot affect the sealed result. Future milestones cannot leak backwards.
        List<Milestone> ordered = milestones.stream().filter(m -> m.tick() <= now)
                .sorted(Comparator.comparingLong(Milestone::tick).thenComparingLong(Milestone::source)
                        .thenComparing(m -> m.signal().toString())).toList();
        Map<Identifier, List<Milestone>> bySignal = new HashMap<>();
        for (Milestone milestone : ordered)
            bySignal.computeIfAbsent(milestone.signal(), ignored -> new ArrayList<>()).add(milestone);
        CalendarInterval interval = calendar.interval(policy.every());
        long count = interval.index(start, now);
        // Keep both endpoints when compressing very old regions. No scan across empty years.
        int samples = (int) Math.min(count, policy.limit());
        List<Entry> result = new ArrayList<>(samples);
        int cursor = 0;
        long cause = 0;
        List<String> choices = policy.choices();
        for (int i = 0; i < samples; i++) {
            long index = samples == 1 ? count : 1 + (count - 1) / (samples - 1) * i + (count - 1) % (samples - 1) * i / (samples - 1);
            long tick = interval.at(start, index);
            while (cursor < ordered.size() && ordered.get(cursor).tick() <= tick) {
                Milestone milestone = ordered.get(cursor++);
                List<String> options = policy.milestones().get(milestone.signal());
                if (options == null) continue;
                choices = options;
                cause = milestone.source();
            }
            int draw = SeededDraw.draw(seed, "regional/v1/" + key + "/" + tick, choices.size());
            result.add(new Entry(tick, cause, choices.get(draw).replace("{era}", calendar.eraLabel(tick, Long.MAX_VALUE, null))));
        }
        List<RegionalEntity> entities = new ArrayList<>();
        Map<String, RegionalEntity> generated = new HashMap<>();
        for (RegionalPolicy.Entity template : policy.entities()) {
            RegionalEntity parent = template.predecessor().map(generated::get).orElse(null);
            if (template.predecessor().isPresent() && parent == null) continue;
            CalendarInterval lifespan = calendar.interval(template.lifespan());
            List<Entry> eligible = new ArrayList<>();
            for (Entry entry : result) {
                if (parent != null && entry.tick() < parent.ended()) continue;
                long ended;
                try {
                    ended = lifespan.at(entry.tick(), 1);
                } catch (ArithmeticException ex) {
                    continue;
                }
                if (ended > now) continue;
                // Required signals must precede birth; forbidden signals must not occur before death.
                if (template.requires().stream().anyMatch(signal -> latest(bySignal, signal, entry.tick()) == null))
                    continue;
                if (template.forbids().stream().anyMatch(signal -> latest(bySignal, signal, ended) != null)) continue;
                eligible.add(entry);
            }
            if (eligible.isEmpty()) continue;
            String drawKey = "regional/entity/v1/" + key.length() + ":" + key + "/" + template.id();
            Entry born = eligible.get(SeededDraw.draw(seed, drawKey + "/born", eligible.size()));
            long ended = lifespan.at(born.tick(), 1);
            List<Long> sources = new ArrayList<>();
            for (Identifier signal : template.requires())
                sources.add(latest(bySignal, signal, born.tick()).source());
            RegionalEntity entity = new RegionalEntity(template.id(), template.kind(),
                    template.names().get(SeededDraw.draw(seed, drawKey + "/name", template.names().size()))
                            .replace("{era}", calendar.eraLabel(born.tick(), Long.MAX_VALUE, null)),
                    born.tick(), ended, template.predecessor(), sources.stream().distinct().sorted().toList());
            entities.add(entity);
            generated.put(entity.id(), entity);
        }
        return new RegionalHistory(now, result, entities);
    }

    private static Milestone latest(Map<Identifier, List<Milestone>> bySignal, Identifier signal, long tick) {
        List<Milestone> events = bySignal.getOrDefault(signal, List.of());
        int lo = 0, hi = events.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (events.get(mid).tick() <= tick) lo = mid + 1;
            else hi = mid;
        }
        return lo == 0 ? null : events.get(lo - 1);
    }
}
