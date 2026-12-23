package com.iafenvoy.causality.runtime;

/**
 * Pure scheduling decisions shared by live sampling and accelerated advancement.
 */
public final class SpatialSchedule {
    private SpatialSchedule() {
    }

    public static boolean sample(boolean players, boolean skipping) {
        return players && !skipping;
    }

    public static long boundary(long now, long end, int period) {
        if (period <= 0) return end;
        long delta = period - Math.floorMod(now, period);
        return delta < end - now ? now + delta : end;
    }
}
