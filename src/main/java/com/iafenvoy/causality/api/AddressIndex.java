package com.iafenvoy.causality.api;

import com.iafenvoy.causality.runtime.engine.Ledger;

import java.util.*;
import java.util.function.LongFunction;

/**
 * Instance-local derived index over the object, residence and geography streams.
 * Use on the server thread, with one instance per consumer and world.
 */
public final class AddressIndex {
    private static final int PAGE_SIZE = 512;
    private static final Cursor START = new Cursor(0, 0, 0);
    private final NavigableSet<String> ids = new TreeSet<>();
    private final NavigableSet<Long> pending = new TreeSet<>();
    private final NavigableMap<String, Long> visible = new TreeMap<>();
    private final NavigableSet<String> idsView = Collections.unmodifiableNavigableSet(this.ids);
    private final NavigableSet<Long> pendingView = Collections.unmodifiableNavigableSet(this.pending);
    private final NavigableMap<String, Long> visibleView = Collections.unmodifiableNavigableMap(this.visible);
    private Cursor cursor = START;
    private Object source;

    /**
     * Sorted IDs ever observed in the object or residence stream.
     */
    public NavigableSet<String> ids() {
        return this.idsView;
    }

    /**
     * Earliest visibility per site as marked by the residence stream.
     */
    public NavigableMap<String, Long> firstVisible() {
        return this.visibleView;
    }

    /**
     * Sorted, deduplicated change ticks. Prehistory is queued at tick zero.
     */
    public NavigableSet<Long> pending() {
        return this.pendingView;
    }

    /**
     * Number of rows read in each stream. A fresh index always rebuilds from zero.
     */
    public Cursor cursor() {
        return this.cursor;
    }

    public void acknowledge(long tick) {
        this.pending.remove(tick);
    }

    public void acknowledgeThrough(long tick) {
        this.pending.headSet(tick, true).clear();
    }

    Update poll(Ledger ledger) {
        return this.poll(ledger.historySource(),
                after -> ledger.objectChanges(after, PAGE_SIZE),
                after -> ledger.residenceChanges(Long.MIN_VALUE, Long.MAX_VALUE, after, PAGE_SIZE),
                after -> ledger.geographyChanges(after, PAGE_SIZE));
    }

    Update poll(Object generation, LongFunction<HistoryPage<HistoryPage.Life>> objects, LongFunction<HistoryPage<HistoryPage.Address>> residences, LongFunction<HistoryPage<HistoryPage.Calibration>> geography) {
        boolean rebuilt = this.source != generation;
        if (rebuilt) this.reset();
        Cursor previous = this.cursor;
        while (true) {
            HistoryPage<HistoryPage.Life> life = objects.apply(this.cursor.life());
            HistoryPage<HistoryPage.Address> move = residences.apply(this.cursor.residence());
            HistoryPage<HistoryPage.Calibration> fixes = geography.apply(this.cursor.geography());
            if (life.gap() || move.gap() || fixes.gap()) {
                if (rebuilt || this.cursor.equals(START))
                    throw new IllegalStateException("Cannot replay address history from zero");
                this.source = null;
                this.reset();
                rebuilt = true;
                continue;
            }
            for (HistoryPage.Life row : life.entries()) {
                this.ids.add(row.id());
                this.enqueue(row.tick());
            }
            for (HistoryPage.Address row : move.entries()) {
                this.ids.add(row.sect());
                this.enqueue(row.tick());
                if (row.firstVisible()) this.visible.put(row.site(), row.tick());
            }
            for (HistoryPage.Calibration fix : fixes.entries()) this.enqueue(fix.tick());
            this.cursor = new Cursor(life.nextCursor(), move.nextCursor(), fixes.nextCursor());
            if (this.cursor.life() == life.highWater() && this.cursor.residence() == move.highWater() && this.cursor.geography() == fixes.highWater()) {
                this.source = generation;
                if (rebuilt) return Update.REBUILT;
                return previous.equals(this.cursor) ? Update.UNCHANGED : Update.ADVANCED;
            }
        }
    }

    private void enqueue(long tick) {
        this.pending.add(Math.max(0, tick));
    }

    private void reset() {
        this.cursor = START;
        this.ids.clear();
        this.pending.clear();
        this.visible.clear();
    }

    public record Cursor(long life, long residence, long geography) {
    }

    public enum Update {
        UNCHANGED, ADVANCED, REBUILT
    }
}
