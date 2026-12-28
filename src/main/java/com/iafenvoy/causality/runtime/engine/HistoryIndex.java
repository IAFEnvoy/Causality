package com.iafenvoy.causality.runtime.engine;

import com.iafenvoy.causality.api.HistoryPage;
import com.iafenvoy.causality.api.HistoryPage.*;
import com.iafenvoy.causality.data.world.Geography;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.*;
import java.util.function.ToLongFunction;

/**
 * Only moves need storage. Object rows retain birth, retirement and final address.
 */
final class HistoryIndex {
    private static final Codec<Location> LOCATION = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("dimension").forGetter(Location::dimension),
            Codec.INT.fieldOf("x").forGetter(Location::blockX),
            Codec.INT.fieldOf("z").forGetter(Location::blockZ),
            Geography.CODEC.fieldOf("place").forGetter(Location::geography)
    ).apply(i, Location::new));

    static final Codec<Calibration> CALIBRATION = RecordCodecBuilder.create(i -> i.group(
            Codec.LONG.fieldOf("revision").forGetter(Calibration::revision),
            Codec.STRING.fieldOf("site").forGetter(Calibration::site),
            Codec.LONG.fieldOf("tick").forGetter(Calibration::tick),
            LOCATION.fieldOf("before").forGetter(Calibration::before),
            LOCATION.fieldOf("after").forGetter(Calibration::after)
    ).apply(i, Calibration::new));

    final List<Calibration> corrections = new ArrayList<>();
    private final Map<String, NavigableMap<Long, Location>> previous = new HashMap<>();

    void correct(Calibration change) {
        this.corrections.add(change);
        this.previous.computeIfAbsent(change.site(), k -> new TreeMap<>()).putIfAbsent(change.tick(), change.before());
    }

    Location at(String key, long tick, LedgerSnapshot.Site current) {
        NavigableMap<Long, Location> history = this.previous.get(key);
        Map.Entry<Long, Location> next = history == null ? null : history.higherEntry(tick);
        return next == null ? current.location() : next.getValue();
    }

    final List<Move> moves = new ArrayList<>();
    final List<Life> lives = new ArrayList<>();
    final List<Address> addresses = new ArrayList<>();
    final Map<String, Address> latest = new TreeMap<>();
    private final Map<String, List<Stay>> stays = new HashMap<>();

    List<Stay> stays(String sect) {
        return List.copyOf(this.stays.getOrDefault(sect, List.of()));
    }

    void restore(Map<String, ObjectStore.Row> rows, List<Move> saved) {
        Map<String, String> initial = new HashMap<>();
        saved.forEach(m -> initial.putIfAbsent(m.sect, m.from));
        rows.forEach((id, row) -> this.collect(id, null, row, initial.getOrDefault(id, row.site), 0));
        saved.forEach(this::move);
        this.finish(0, 0);
    }

    void commit(Map<String, ObjectStore.Row> rows, Map<String, ObjectStore.Row> writes, long tick) {
        int l = this.lives.size(), a = this.addresses.size();
        writes.forEach((id, row) -> this.collect(id, rows.get(id), row, row.site, tick));
        this.finish(l, a);
    }

    private void collect(String id, ObjectStore.Row old, ObjectStore.Row row, String initial, long moveTick) {
        if (old == null) {
            this.lives.add(new Life(id, row.type, row.born, row.origin, true));
            if (!initial.isEmpty()) this.addresses.add(new Address(id, initial, row.born, row.origin, true, false));
        } else if (!old.site.equals(row.site)) {
            this.move(new Move(id, old.site, row.site, moveTick, row.version));
        }
        if (row.death != null && (old == null || old.death == null)) {
            this.lives.add(new Life(id, row.type, row.death, row.endEvent, false));
            if (!row.site.isEmpty())
                this.addresses.add(new Address(id, row.site, row.death, row.endEvent, false, false));
        }
    }

    private void move(Move m) {
        this.moves.add(m);
        this.addresses.add(new Address(m.sect, m.from, m.tick, m.event, false, false));
        this.addresses.add(new Address(m.sect, m.to, m.tick, m.event, true, false));
    }

    private void finish(int l, int a) {
        if (l < this.lives.size()) this.lives.subList(l, this.lives.size()).sort(Comparator.comparingLong(Life::eventId)
                .thenComparing(Life::born).thenComparing(Life::id));
        if (a == this.addresses.size()) return;
        this.addresses.subList(a, this.addresses.size()).sort(Comparator.comparingLong(Address::eventId)
                .thenComparing(Address::arrived).thenComparing(Address::sect));
        for (; a < this.addresses.size(); a++) {
            Address d = this.addresses.get(a);
            if (!this.latest.containsKey(d.site())) {
                d = new Address(d.sect(), d.site(), d.tick(), d.eventId(), d.arrived(), true);
                this.addresses.set(a, d);
            }
            this.latest.put(d.site(), d);
            List<Stay> list = this.stays.computeIfAbsent(d.sect(), _ -> new LinkedList<>());
            if (d.arrived())
                list.add(new Stay(d.site(), d.tick(), d.eventId(), OptionalLong.empty(), OptionalLong.empty()));
            else {
                Stay prev = list.removeLast();
                list.add(new Stay(prev.site(), prev.fromTick(), prev.fromEvent(),
                        OptionalLong.of(d.tick()), OptionalLong.of(d.eventId())));
            }
        }
    }

    static <T> HistoryPage<T> page(List<T> rows, ToLongFunction<T> time, long from, long through, long after, int limit) {
        if (from > through || after < 0 || limit < 1 || limit > 1024)
            throw new IllegalArgumentException("Invalid history range");
        if (after > rows.size()) return new HistoryPage<>(List.of(), 0, rows.size(), true);
        int cursor = (int) after;
        List<T> result = new ArrayList<>();
        while (cursor < rows.size() && cursor - after < 4096 && result.size() < limit) {
            T row = rows.get(cursor++);
            long tick = time.applyAsLong(row);
            if (tick >= from && tick <= through) result.add(row);
        }
        return new HistoryPage<>(result, cursor, rows.size(), false);
    }

    record Move(String sect, String from, String to, long tick, long event) {
        static final Codec<Move> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("sect").forGetter(Move::sect),
                Codec.STRING.fieldOf("from").forGetter(Move::from),
                Codec.STRING.fieldOf("to").forGetter(Move::to),
                Codec.LONG.fieldOf("tick").forGetter(Move::tick),
                Codec.LONG.fieldOf("event").forGetter(Move::event)
        ).apply(i, Move::new));
    }
}
