package com.iafenvoy.causality.api;

import java.nio.charset.StandardCharsets;
import java.util.*;

public final class RegionalApiTest {
    static void main(String[] args) {
        addressIndex();
        seededSelection();
        System.out.println("PASS regional API: address replay, incremental polling and legacy seeded selection");
    }

    private static void addressIndex() {
        Streams streams = new Streams();
        AddressIndex daily = new AddressIndex();
        AddressIndex batch = new AddressIndex();
        streams.lives.add(new HistoryPage.Life("10", "sect", -9, 1, true));
        streams.addresses.add(new HistoryPage.Address("10", "home", -9, 1, true, true));
        check(streams.poll(daily) == AddressIndex.Update.REBUILT, "initial replay");
        check(daily.pending().equals(Set.of(0L)), "negative ticks clamp to zero");
        daily.acknowledgeThrough(0);
        streams.addresses.add(new HistoryPage.Address("10", "home", 8, 2, false, false));
        streams.addresses.add(new HistoryPage.Address("10", "away", 8, 2, true, true));
        streams.addresses.add(new HistoryPage.Address("10", "away", 8, 3, false, false));
        streams.addresses.add(new HistoryPage.Address("10", "home", 8, 3, true, false));
        check(streams.poll(daily) == AddressIndex.Update.ADVANCED, "same-tick moves");
        check(daily.pending().equals(Set.of(8L)), "moves deduplicated across pages");
        daily.acknowledge(8);
        check(streams.poll(daily) == AddressIndex.Update.UNCHANGED && daily.pending().isEmpty(), "consumed ticks stay consumed");

        streams.fixes.add(new HistoryPage.Calibration(1, "home", 8, null, null));
        streams.lives.add(new HistoryPage.Life("2", "sect", 3, 4, true));
        check(streams.poll(daily) == AddressIndex.Update.ADVANCED, "late entries");
        check(daily.pending().equals(Set.of(3L, 8L)) && daily.pending().first() == 3, "late and requeued ticks");
        streams.poll(batch);
        batch.acknowledgeThrough(0);
        same(daily, batch);
        check(List.copyOf(daily.ids()).equals(List.of("10", "2")), "sorted ids");
        check(daily.firstVisible().equals(Map.of("home", -9L, "away", 8L)), "raw first visibility");

        AddressIndex reopened = new AddressIndex();
        streams.poll(reopened);
        reopened.acknowledgeThrough(0);
        same(daily, reopened);

        // Only the geography cursor gaps. Replay must restore all three projections.
        streams.fixes.clear();
        daily.acknowledgeThrough(8);
        check(streams.poll(daily) == AddressIndex.Update.REBUILT, "one stream gap rebuilds all streams");
        check(daily.pending().equals(Set.of(0L, 3L, 8L)), "gap replay includes acknowledged rows");
        check(daily.cursor().equals(new AddressIndex.Cursor(2, 5, 0)), "all replay cursors");

        // A replacement may have the same lengths and different history.
        streams.generation = new Object();
        streams.lives.set(1, new HistoryPage.Life("3", "sect", 4, 4, true));
        streams.addresses.set(2, new HistoryPage.Address("10", "branch", 8, 2, true, true));
        streams.addresses.set(3, new HistoryPage.Address("10", "branch", 8, 3, false, false));
        check(streams.poll(daily) == AddressIndex.Update.REBUILT, "equal-length replacement");
        check(daily.ids().equals(Set.of("10", "3")) && daily.pending().equals(Set.of(0L, 4L, 8L)), "replacement ids and ticks");
        check(daily.firstVisible().equals(Map.of("home", -9L, "branch", 8L)), "replacement visibility");
    }

    private static void same(AddressIndex a, AddressIndex b) {
        check(a.cursor().equals(b.cursor()) && a.ids().equals(b.ids()) && a.pending().equals(b.pending())
                && a.firstVisible().equals(b.firstVisible()), "batch, incremental and restart parity");
    }

    private static final class Streams {
        private Object generation = new Object();
        private final List<HistoryPage.Life> lives = new ArrayList<>();
        private final List<HistoryPage.Address> addresses = new ArrayList<>();
        private final List<HistoryPage.Calibration> fixes = new ArrayList<>();

        AddressIndex.Update poll(AddressIndex index) {
            return index.poll(this.generation, after -> page(this.lives, after),
                    after -> page(this.addresses, after), after -> page(this.fixes, after));
        }

        private static <T> HistoryPage<T> page(List<T> rows, long after) {
            if (after > rows.size()) return new HistoryPage<>(List.of(), 0, rows.size(), true);
            int end = (int) Math.min(rows.size(), after + 1);
            return new HistoryPage<>(rows.subList((int) after, end), end, rows.size(), false);
        }
    }

    private record House(String id, String land, String site) {}

    private static void seededSelection() {
        List<House> houses = List.of(new House("1", "东陆", "甲"), new House("10", "东陆", "乙"),
                new House("11", "东陆", "乙"), new House("2", "东陆", "丙"), new House("3", "东陆", "丁"),
                new House("4", "west", "e"), new House("5", " ", "skip"));
        for (long seed : new long[]{0, 1, -17, Long.MIN_VALUE, Long.MAX_VALUE}) {
            NavigableMap<String, List<SeededSelection.Pick<House>>> actual = SeededSelection.byRegion(seed, houses, House::land, House::site, 3);
            TreeMap<String, List<House>> groups = new TreeMap<>();
            for (House h : houses) {
                if (!h.land().isBlank()) groups.computeIfAbsent(h.land(), unused -> new ArrayList<>()).add(h);
            }
            check(List.copyOf(actual.keySet()).equals(List.copyOf(groups.keySet())), "continent order and blank filtering");
            groups.forEach((land, rows) -> {
                rows.sort(Comparator.comparing(h -> legacyHash(seed + "/" + land + "/" + h.site())));
                List<SeededSelection.Pick<House>> picks = actual.get(land);
                int rotation = Math.floorMod(UUID.fromString(legacyHash(seed + "/" + land)).getLeastSignificantBits(), 3);
                check(rotation == Math.floorMod(SeededSelection.regionSeed(seed, land), 3), "theme rotation");
                check(picks.size() == Math.min(3, rows.size()), "per-region count");
                for (int i = 0; i < picks.size(); i++) {
                    House h = rows.get(i);
                    SeededSelection.Pick<House> pick = picks.get(i);
                    check(pick.candidate() == h && pick.next() == rows.get((i + 1) % rows.size()), "candidate and partner");
                    SplittableRandom old = new SplittableRandom(UUID.fromString(legacyHash(seed + "/" + land + "/" + h.site())).getMostSignificantBits());
                    SplittableRandom current = pick.random();
                    for (int draw = 0; draw < 8; draw++) {
                        check(current.nextLong() == old.nextLong(), "RNG sequence");
                    }
                    String token = land + "/" + h.site() + "/" + h.id();
                    check(SeededSelection.stableId(token).toString().equals(legacyHash(token)), "existing book token");
                }
            });
        }
    }

    private static String legacyHash(String key) {
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
