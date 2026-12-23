package com.iafenvoy.causality.runtime.engine;

import com.mojang.serialization.Codec;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/**
 * Discovered immutable geography only: never loads chunks or queries the atlas.
 */
final class OfflineContinents {
    static final Codec<OfflineContinents> CODEC = Codec.unboundedMap(Codec.STRING, LedgerSnapshot.Scheduled.CODEC)
            .xmap(OfflineContinents::new, state -> Map.copyOf(state.known));
    private final Map<String, LedgerSnapshot.Scheduled> known = new TreeMap<>();

    OfflineContinents(Map<String, LedgerSnapshot.Scheduled> known) {
        this.known.putAll(known);
    }

    boolean remember(String key, Ledger.Origin origin) {
        if (origin.geography() == null || origin.geography().continent().isEmpty()) return false;
        Ledger.Origin abstractOrigin = new Ledger.Origin(null, "", origin.dimension(), origin.x(), origin.z(),
                origin.geography(), origin.blockX(), origin.blockZ());
        return this.known.putIfAbsent(key, new LedgerSnapshot.Scheduled(0, 0, "causality:continent_active", abstractOrigin)) == null;
    }

    Map<String, LedgerSnapshot.Scheduled> known() {
        return Collections.unmodifiableMap(this.known);
    }

    static int period(Program plan) {
        return plan.simulation().sect() && plan.subscriptions().containsKey("causality:continent_active")
                ? plan.simulation().offlineTicks() : 0;
    }
}
