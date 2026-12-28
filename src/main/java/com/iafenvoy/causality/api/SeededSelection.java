package com.iafenvoy.causality.api;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Function;

/**
 * Deterministic, world-seeded selection within independently ranked regions.
 */
public final class SeededSelection {
    private SeededSelection() {
    }

    public record Pick<T>(T candidate, T next, long randomSeed) {
        public SplittableRandom random() {
            return new SplittableRandom(this.randomSeed);
        }
    }

    public static UUID stableId(String key) {
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
    }

    public static long regionSeed(long seed, String region) {
        return stableId(seed + "/" + region).getLeastSignificantBits();
    }

    /**
     * Skips blank regions and takes up to limit candidates from each region.
     * Rank by the UUID text of seed/region/key, retaining input encounter order for ties.
     * Each pick's neighbor is the next candidate in the full region ranking, wrapping to the first.
     * The caller selects eligible candidates and supplies stable keys and encounter order.
     */
    public static <T> NavigableMap<String, List<Pick<T>>> byRegion(long seed, Collection<T> candidates, Function<? super T, String> region, Function<? super T, String> key, int limit) {
        if (limit < 0) throw new IllegalArgumentException("Negative selection limit");
        record Ranked<T>(T candidate, UUID rank) {
        }
        Map<String, List<Ranked<T>>> groups = new TreeMap<>();
        for (T candidate : candidates) {
            String name = region.apply(candidate);
            if (!name.isBlank()) {
                UUID rank = stableId(seed + "/" + name + "/" + key.apply(candidate));
                groups.computeIfAbsent(name, unused -> new ArrayList<>()).add(new Ranked<>(candidate, rank));
            }
        }

        NavigableMap<String, List<Pick<T>>> result = new TreeMap<>();
        groups.forEach((name, rows) -> {
            rows.sort(Comparator.comparing(row -> row.rank().toString()));
            int count = Math.min(limit, rows.size());
            ArrayList<Pick<T>> picks = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                Ranked<T> row = rows.get(i);
                Ranked<T> next = rows.get((i + 1) % rows.size());
                picks.add(new Pick<>(row.candidate(), next.candidate(), row.rank().getMostSignificantBits()));
            }
            result.put(name, List.copyOf(picks));
        });
        return Collections.unmodifiableNavigableMap(result);
    }
}
