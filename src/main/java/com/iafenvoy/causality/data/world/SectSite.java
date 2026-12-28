package com.iafenvoy.causality.data.world;

import com.iafenvoy.causality.runtime.engine.Ledger;

/**
 * Physical survey, independent of the occupant's life and death. No Sect runtime types.
 */
public record SectSite(String key, String name, String tier, boolean generated, Ledger.Origin origin) {
    public enum Use {
        OCCUPIED, SUCCESSION, RUIN
    }

    public record Holding(SectSite site, WorldObject lastHolder, boolean vacant) {
        public Holding(SectSite site, WorldObject lastHolder) {
            this(site, lastHolder, !lastHolder.alive());
        }

        public Use use() {
            if (this.vacant || !this.lastHolder.alive()) return Use.RUIN;
            return this.lastHolder.parent().isEmpty() ? Use.OCCUPIED : Use.SUCCESSION;
        }
    }

    public record Occupancy(WorldObject sect, SectSite site, Geography geography) {
        public String state() {
            if (!this.sect.alive()) return "EXTINCT";
            if (this.site == null) return "VIRTUAL";
            return this.sect.parent().isEmpty() ? "RESIDENT" : "SUCCESSOR";
        }
    }
}
