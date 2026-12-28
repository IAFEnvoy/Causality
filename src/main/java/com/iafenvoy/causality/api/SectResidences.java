package com.iafenvoy.causality.api;

import com.iafenvoy.causality.data.world.Geography;

import java.util.*;

/**
 * Immutable end-of-tick snapshot. Reacquire after rollback or a change of world.
 */
public final class SectResidences {
    private final NavigableMap<String, Residence> sites;
    private final Map<String, String> bySect;

    public SectResidences(Map<String, Residence> sites, Map<String, String> bySect) {
        this.sites = new TreeMap<>(sites);
        this.bySect = Map.copyOf(bySect);
    }

    /**
     * A predecessor resolves to its old site, even when vacant or occupied by a successor.
     */
    public Optional<Residence> forSect(String id) {
        return Optional.ofNullable(this.bySect.get(id)).map(this.sites::get);
    }

    public Optional<Residence> site(String key) {
        return Optional.ofNullable(this.sites.get(key));
    }

    /**
     * Start with an empty key, then pass the last returned key.
     */
    public List<Residence> page(String continent, String afterExclusive, int limit) {
        if (limit < 1 || limit > 512) throw new IllegalArgumentException("Expected limit in 1..512");
        Objects.requireNonNull(continent);
        return this.sites.tailMap(afterExclusive, false).values().stream().filter(r -> continent.equals(r.geography().continent())).limit(limit).toList();
    }

    public record Residence(String key, String dimension, int blockX, int blockZ, Geography geography,
                            Optional<String> occupant, long effectiveTick, long version) {
    }
}
