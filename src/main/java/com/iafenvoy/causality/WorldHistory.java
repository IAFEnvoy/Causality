package com.iafenvoy.causality;

import static com.iafenvoy.causality.runtime.ServerRuntime.active;

import com.iafenvoy.causality.runtime.Ledger;

import java.util.*;

/**
 * Read-only server-thread view. Resolves the ledger anew after a world restore.
 */
public final class WorldHistory {
    public Optional<RegionalHistory> regionalHistory(String key) { return Ledger.get().regionalHistory(key); }
    public List<EventInstance> instances() { return Ledger.get().instances(); }
    public List<EventInstance> instances(net.minecraft.resources.Identifier series, String key) {
        return Ledger.get().instances(series).stream().filter(e -> e.scope().equals(key))
                .sorted(Comparator.comparingLong(EventInstance::edition)).toList();
    }
    public Optional<EventInstance> instance(net.minecraft.resources.Identifier series, String key, long edition) {
        return Ledger.get().instance(series, key, edition);
    }
    public Optional<EventInstance> currentInstance(net.minecraft.resources.Identifier series, String key) {
        return Ledger.get().instance(series, key, 0);
    }
    public List<Relation> relations(String id, long tick) { return Ledger.get().relations(id, tick); }
    public List<Relation> relationHistory(String id) { return Ledger.get().relationHistory(id); }

    public List<WorldObject> objects(boolean includeRetired) {
        return Ledger.get().objects(active(), includeRetired);
    }

    public Optional<WorldObject> object(String id) {
        return Ledger.get().object(active(), id);
    }

    public List<Long> history(String id, long beforeExclusive, int limit) {
        return Ledger.get().objectHistory(id, beforeExclusive, limit);
    }

    public Set<Long> causes(long event) {
        return Ledger.get().causes(event);
    }

    public String trace(long event) {
        return Ledger.get().trace(event);
    }
}
