package com.iafenvoy.causality.runtime.engine;

import com.iafenvoy.causality.api.CausalityEvents.*;
import com.iafenvoy.causality.api.HistoryPage.Fact;
import com.iafenvoy.causality.data.event.EventInstance;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;

import java.util.*;

final class SettlementLog {
    private static final Codec<Object> VALUE = Codec.STRING.xmap(s -> switch (s.charAt(0)) {
        case 's' -> s.substring(1);
        case 'i' -> Integer.valueOf(s.substring(1));
        case 'l' -> Long.valueOf(s.substring(1));
        case 'b' -> Boolean.valueOf(s.substring(1));
        default -> throw new IllegalArgumentException("Unknown fact type");
    }, v -> (v instanceof String ? "s" : v instanceof Long ? "l" : v instanceof Integer ? "i" : "b") + v);
    static final Codec<SettlementLog> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.unboundedMap(Codec.STRING, Stamp.CODEC).fieldOf("requests").forGetter(l -> l.requests),
            Change.CODEC.listOf().fieldOf("changes").forGetter(l -> l.changes),
            Codec.BOOL.fieldOf("incomplete").forGetter(l -> l.incomplete)
    ).apply(i, SettlementLog::new));
    private final List<Change> changes;
    private final boolean incomplete;
    final Map<String, Stamp> requests;
    final Map<Long, Fact> facts = new HashMap<>();
    private final Map<Stage, Long> ticks = new HashMap<>();

    void record(String key, Stamp stamp) {
        this.requests.put(key, stamp);
        this.indexFact(key, stamp);
    }

    private void indexFact(String key, Stamp stamp) {
        stamp.facts.ifPresent(values -> this.facts.put(stamp.event, new Fact(stamp.event, values.get("occurred") instanceof Long t ? t : stamp.tick, stamp.tick, key, values)));
    }

    SettlementLog(boolean incomplete) {
        this(Map.of(), List.of(), incomplete);
    }

    private SettlementLog(Map<String, Stamp> requests, List<Change> changes, boolean incomplete) {
        this.requests = new TreeMap<>(requests);
        requests.forEach(this::indexFact);
        this.changes = new ArrayList<>(changes);
        this.incomplete = incomplete;
        changes.forEach(this::index);
    }

    private void index(Change c) {
        this.ticks.putIfAbsent(new Stage(c.row.key(), c.row.stage()), c.tick);
    }

    void append(Collection<EventInstance> rows, long tick, String actor) {
        for (EventInstance row : rows) {
            Change c = new Change(row, tick, actor);
            this.changes.add(c);
            this.index(c);
        }
    }

    OptionalLong effectiveTick(Identifier series, String scope, long edition, String stage) {
        Long t = this.ticks.get(new Stage(EventInstance.lane(series, scope) + "/" + edition, stage));
        return t == null ? OptionalLong.empty() : OptionalLong.of(t);
    }

    Page page(Ledger ledger, long after, int limit, Set<Identifier> filter) {
        if (after < 0 || limit < 1 || limit > 1024)
            throw new IllegalArgumentException("Invalid cursor or limit");
        if (after > this.changes.size()) return new Page(List.of(), 0, true);
        int cursor = (int) after;
        List<Entry> out = new ArrayList<>();
        while (cursor < this.changes.size() && out.size() < limit && cursor - after < 4096) {
            Change c = this.changes.get(cursor);
            EventInstance row = c.row;
            if (row.updated() > ledger.serial() || c.tick > ledger.time()) break;
            cursor++;
            if (!filter.isEmpty() && !filter.contains(row.series())) continue;
            Set<String> actors = new TreeSet<>(row.results().keySet());
            if (!c.actor.isEmpty()) actors.add(c.actor);
            out.add(new Entry(cursor, row.updated(), c.tick, row.series(), row.scope(), row.edition(), row.stage(), actors, row.results(), ledger.causes(row.updated())));
        }
        return new Page(out, cursor, this.incomplete && after == 0);
    }

    private record Stage(String key, String stage) {
    }

    record Stamp(String payload, long event, long tick, Optional<Map<String, Object>> facts) {
        static final Codec<Stamp> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("payload").forGetter(Stamp::payload),
                Codec.LONG.fieldOf("id").forGetter(Stamp::event),
                Codec.LONG.fieldOf("tick").forGetter(Stamp::tick),
                Codec.unboundedMap(Codec.STRING, VALUE).optionalFieldOf("facts").forGetter(Stamp::facts)
        ).apply(i, Stamp::new));

        Response response(Status status) {
            return new Response(status, Optional.of(new Receipt(this.event, this.tick)), "");
        }
    }

    record Change(EventInstance row, long tick, String actor) {
        static final Codec<Change> CODEC = RecordCodecBuilder.create(i -> i.group(
                EventInstance.CODEC.fieldOf("row").forGetter(Change::row),
                Codec.LONG.fieldOf("tick").forGetter(Change::tick),
                Codec.STRING.fieldOf("actor").forGetter(Change::actor)
        ).apply(i, Change::new));
    }
}
