package com.iafenvoy.causality.data.world;

import com.iafenvoy.saturn.data.naming.LocalizedName;

import java.util.Map;
import java.util.Optional;

/**
 * Immutable logical object projection; relations reference IDs, including historical counterparts.
 */
public record WorldObject(String id, String type, String name, String region, String parent, long born, Long death,
                          long origin, long lastEvent, Map<String, Integer> stats, Map<String, String> relations,
                          Optional<LocalizedName> localizedName) {
    public boolean alive() {
        return this.death == null;
    }
}
