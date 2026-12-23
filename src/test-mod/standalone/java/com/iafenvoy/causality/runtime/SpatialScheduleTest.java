package com.iafenvoy.causality.runtime;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Run with Gradle spatialScheduleTest; no Minecraft server required. */
public final class SpatialScheduleTest {
    public static void main(String[] args) {
        check(!SpatialSchedule.sample(false, false), "empty server");
        check(!SpatialSchedule.sample(false, true), "empty skip");
        check(!SpatialSchedule.sample(true, true), "retreat");
        check(SpatialSchedule.sample(true, false), "online discovery");
        check(SpatialSchedule.boundary(90, 1000, 0) == 1000, "disabled");
        check(SpatialSchedule.boundary(100, 1000, 100) == 200, "strict successor");
        check(SpatialSchedule.boundary(-101, 1000, 100) == -100, "negative time");
        check(SpatialSchedule.boundary(Long.MAX_VALUE - 5, Long.MAX_VALUE, 100) == Long.MAX_VALUE,
                "overflow safe");
        Random random = new Random(20502);
        for (int i = 0; i < 10000; i++) {
            int period = 1 + random.nextInt(200), end = 1 + random.nextInt(2000);
            List<Long> expected = new ArrayList<>(), jumped = new ArrayList<>(), resumed = new ArrayList<>();
            for (long t = 1; t <= end; t++) if (t % period == 0) expected.add(t);
            long now = 0;
            while (now < end) {
                now = SpatialSchedule.boundary(now, end, period);
                if (now % period == 0) jumped.add(now);
            }
            // Arbitrary timer, quota-yield and save/reload boundaries must preserve the cadence.
            now = 0;
            while (now < end) {
                long target = Math.min(end, now + 1 + random.nextInt(43));
                now = SpatialSchedule.boundary(now, target, period);
                if (now % period == 0) resumed.add(now);
            }
            check(expected.equals(jumped), "jump cadence");
            check(expected.equals(resumed), "resume cadence");
        }
        System.out.println("PASS SIM-02 SKIP-02: sampling gates, disabled/negative/overflow boundaries, 10000 cadence and resume cases");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
