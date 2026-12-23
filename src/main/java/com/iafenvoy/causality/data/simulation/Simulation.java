package com.iafenvoy.causality.data.simulation;

import net.neoforged.fml.ModList;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

public record Simulation(int regionChunks, int sampleTicks, int worldTicks, int radius, RegionProvider provider,
                         String language, String sectType, TimeScale timeScale, Map<String, Tier> tiers,
                         Optional<RegionalPolicy> regionalHistory, int offlineTicks) {
    public static final Set<String> SPATIAL = Set.of("continent", "domain", "dimension", "region", "local");
    public static final Simulation DEFAULT = new Simulation(32, 20, 0, 0, RegionProvider.GRID, "en_us", null, TimeScale.DEFAULT, Map.of(), Optional.empty());

    public Simulation {
        if (offlineTicks < 0) throw new IllegalArgumentException("offline_ticks must be non-negative");
        tiers = Map.copyOf(tiers);
        for (String key : tiers.keySet())
            if (!key.equals("world") && !SPATIAL.contains(key))
                throw new IllegalArgumentException("Unknown simulation tier " + key);
    }

    public Simulation(int regionChunks, int sampleTicks, int worldTicks, int radius, RegionProvider provider, String language, String sectType, TimeScale timeScale, Map<String, Tier> tiers, Optional<RegionalPolicy> regionalHistory) {
        this(regionChunks, sampleTicks, worldTicks, radius, provider, language, sectType, timeScale, tiers, regionalHistory, 0);
    }

    public int interval(String kind) {//FIXME::
        Tier tier = this.tiers.get(kind);
        return tier != null ? tier.interval() : kind.equals("world") ? this.worldTicks : this.sampleTicks;
    }

    public int quota(String kind) {
        Tier tier = this.tiers.get(kind);
        return tier == null ? Integer.MAX_VALUE : tier.budget();
    }

    public boolean sect() {
        return this.provider.requiresAtlas();
    }

    public static boolean sectInstalled() {
        return ModList.get().isLoaded("sect");
    }
}
