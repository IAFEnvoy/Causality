package com.iafenvoy.causality;

import com.iafenvoy.causality.runtime.Ledger;

/**
 * Server thread only. Requests advance the shared ledger, not vanilla day time.
 */
public final class CausalityTime {
    private CausalityTime() {
    }

    public static long now() {
        return Ledger.get().time();
    }

    public static WorldCalendar calendar() {
        return Ledger.get().calendar();
    }

    public static WorldCalendar.Date date() {
        var ledger = Ledger.get();
        return ledger.calendar().at(ledger.time());
    }

    public static long skip(String duration) {
        var ledger = Ledger.get();
        return ledger.skip(ledger.calendar().duration(ledger.time(), duration));
    }

    public static boolean cancel() {
        return Ledger.get().cancelSkip();
    }

    public static boolean skipping() {
        return Ledger.get().skipping();
    }

    public static long target() {
        return Ledger.get().target();
    }
}
