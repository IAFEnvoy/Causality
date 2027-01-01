package com.iafenvoy.causality.api;

import com.iafenvoy.causality.data.event.EventInstance;
import com.iafenvoy.causality.data.world.RegionalHistory;
import com.iafenvoy.causality.data.world.Relation;
import com.iafenvoy.causality.data.world.WorldObject;
import com.iafenvoy.causality.runtime.engine.Ledger;
import com.iafenvoy.causality.runtime.engine.ServerRuntime;
import net.minecraft.resources.Identifier;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.iafenvoy.causality.runtime.engine.ServerRuntime.active;

/**
 * Read-only server-thread view. Resolves the ledger anew after a world restore.
 */
public final class WorldHistory {
    /**
     * Same entry can belong to the world, multiple locations and several individuals.
     */
    public List<ScopedHistory.Entry> history(ScopedHistory.Scope scope, long from, long through, long knownAt) {
        return ScopedHistory.of(ServerRuntime.server()).query(scope, from, through, knownAt);
    }

    /**
     * Bounded append-order history read. The cursor is the next archive offset and remains stable
     * while new entries are appended. Capture highWater on the first page to bound a multi-page read.
     */
    public HistoryPage<ScopedHistory.Entry> historyPage(ScopedHistory.Scope scope, Identifier kind, String parent, long from, long through, long knownAt, long after, int limit) {
        return ScopedHistory.of(ServerRuntime.server()).queryPage(scope, kind, parent, from, through, knownAt, after, limit);
    }

    /**
     * Use the first page's highWater for subsequent pages on this branch.
     */
    public HistoryPage<ScopedHistory.Entry> historyPage(ScopedHistory.Scope scope, Identifier kind, String parent, long from, long through, long knownAt, long after, int limit, long highWater) {
        return ScopedHistory.of(ServerRuntime.server()).queryPage(scope, kind, parent, from, through, knownAt, after, limit, highWater);
    }

    /**
     * Recent matching entries, returned newest append first without assembling the whole archive.
     */
    public HistoryPage<ScopedHistory.Entry> recentHistoryPage(ScopedHistory.Scope scope, Identifier kind, String parent, long from, long through, long knownAt, long before, int limit) {
        return ScopedHistory.of(ServerRuntime.server()).recentPage(scope, kind, parent, from, through, knownAt, before, limit);
    }

    public HistoryPage<ScopedHistory.Entry> causalHistoryPage(String parent, long after, int limit) {
        return ScopedHistory.of(ServerRuntime.server()).causalPage(parent, after, limit);
    }

    public HistoryPage<ScopedHistory.Entry> graphHistoryPage(long after, int limit, long highWater) {
        return ScopedHistory.of(ServerRuntime.server()).graphPage(after, limit, highWater);
    }

    public Optional<RegionalHistory> regionalHistory(String key) {
        return Ledger.get().regionalHistory(key);
    }

    public List<EventInstance> instances() {
        return Ledger.get().instances();
    }

    public List<EventInstance> instances(Identifier series, String key) {
        return Ledger.get().instances(series).stream().filter(e -> e.scope().equals(key)).sorted(Comparator.comparingLong(EventInstance::edition)).toList();
    }

    public Optional<EventInstance> instance(Identifier series, String key, long edition) {
        return Ledger.get().instance(series, key, edition);
    }

    public Optional<EventInstance> currentInstance(Identifier series, String key) {
        return Ledger.get().instance(series, key, 0);
    }

    public List<Relation> relations(String id, long tick) {
        return Ledger.get().relations(id, tick);
    }

    public List<Relation> relationHistory(String id) {
        return Ledger.get().relationHistory(id);
    }

    /**
     * Empty when the requested tick has not settled or the ledger is unavailable.
     */
    public Optional<SectResidences> residences(long tick) {
        return Ledger.get().residences(tick);
    }

    public Optional<HistoryPage.Fact> historicalFact(long eventId) {
        return Ledger.get().historicalFact(eventId);
    }

    public HistoryPage<HistoryPage.Life> objectChanges(long after, int limit) {
        return Ledger.get().objectChanges(after, limit);
    }

    /**
     * Drain all three streams against the current ledger, replaying after a gap or source replacement.
     */
    public AddressIndex.Update poll(AddressIndex index) {
        return index.poll(Ledger.get());
    }

    public HistoryPage<HistoryPage.Address> residenceChanges(long from, long through, long after, int limit) {
        return Ledger.get().residenceChanges(from, through, after, limit);
    }

    public long geographyRevision() {
        return Ledger.get().geographyRevision();
    }

    public HistoryPage<HistoryPage.Calibration> geographyChanges(long after, int limit) {
        return Ledger.get().geographyChanges(after, limit);
    }

    public List<HistoryPage.Stay> residenceHistory(String sect) {
        return Ledger.get().residenceHistory(sect);
    }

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
