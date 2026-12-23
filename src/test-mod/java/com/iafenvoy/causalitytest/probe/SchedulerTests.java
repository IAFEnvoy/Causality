package com.iafenvoy.causalitytest.probe;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.runtime.engine.Frames;
import com.iafenvoy.causality.runtime.engine.Ledger;
import com.iafenvoy.causality.runtime.engine.Program;
import net.minecraft.core.RegistryAccess;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.MinecraftServer;

import java.util.*;

final class SchedulerTests {
    static void frames(GameTestHelper test) {
        MinecraftServer server = test.getLevel().getServer();
        JsonObject profile =
                TestProgram.profile(server.registryAccess());
        profile.getAsJsonArray("entries").add("example:spatial");
        JsonObject event =
                JsonParser.parseString(
                                """
                                {"scope":{"kind":"region"},"facts":{"visits":0},"rules":[{"id":"touch","on":"causality:region_active","then":[{"type":"causality:add","fact":"visits","amount":1}]}]}
                                """)
                        .getAsJsonObject();
        Program plan = TestProgram.compile(profile, event);
        ArrayList<Ledger.Origin> rows = new ArrayList<>();
        for (int i = -256; i < 256; i++)
            rows.add(new Ledger.Origin(null, "", "minecraft:overworld", i, 0));
        Ledger original = new Ledger();
        try (Frames frames = new Frames()) {
            frames.submit(original, plan, rows);
            Ledger restored = new Ledger(original.snapshot());
            long deadline = System.nanoTime() + 2_000_000_000L;
            while (!frames.commit(restored, plan) && System.nanoTime() < deadline) Thread.yield();
            test.assertTrue(
                    restored.pending() == 16 && original.pending() == 0,
                    "stale worker applied or cells not deduplicated");
            for (int i = 0; i < 20 && restored.pending() > 0; i++) restored.tick(plan);
            test.assertTrue(
                    restored.serial() == 16 && restored.time() == 1, "spatial commit order");
        }
        test.succeed();
    }

    static void backlog(GameTestHelper test) {
        MinecraftServer server = test.getLevel().getServer();
        JsonObject profile =
                TestProgram.profile(server.registryAccess());
        profile.getAsJsonArray("entries").add("example:batch");
        JsonObject event =
                JsonParser.parseString(
                                """
                                {"scope":{"kind":"local"},"facts":{"done":false},"rules":[{"id":"arm","on":"example:arm","then":[{"type":"causality:schedule","key":"job","delay":1,"signal":"example:due"}]},{"id":"far","on":"example:far","then":[{"type":"causality:schedule","key":"job","delay":1000000,"signal":"example:due"}]},{"id":"finish","on":"example:due","then":[{"type":"causality:set","fact":"done","value":true}]}]}
                                """)
                        .getAsJsonObject();
        Program plan = TestProgram.compile(profile, event);
        Ledger ledger = new Ledger();
        int n = 0;
        for (int size : new int[] {100, 1000, 10000}) {
            while (n < size)
                ledger.fire(
                        plan,
                        new Ledger.Origin(null, "", "minecraft:overworld", n++, 0),
                        "example:far",
                        null);
            long[] timings = new long[2000];
            for (int i = -500; i < timings.length; i++) {
                long start = System.nanoTime();
                ledger.tick(plan);
                if (i >= 0) timings[i] = System.nanoTime() - start;
            }
            Arrays.sort(timings);
            Causality.LOGGER.info(
                    "idle timers={} p50={} p95={} p99={} ns",
                    size,
                    timings[1000],
                    timings[1900],
                    timings[1980]);
            test.assertTrue(ledger.serial() == size && ledger.pending() == size, "idle work fired");
        }
        Ledger burst = new Ledger();
        for (int i = 0; i < 512; i++)
            burst.fire(
                    plan,
                    new Ledger.Origin(null, "", "minecraft:overworld", i, 0),
                    "example:arm",
                    null);
        Ledger control = new Ledger(burst.snapshot());
        burst.tick(plan);
        int remaining = burst.pending();
        burst = new Ledger(burst.snapshot());
        int frames = 1;
        while (burst.pending() > 0 && frames < 513) {
            burst.tick(plan);
            frames++;
        }
        for (int i = 0; i < 513 && control.pending() > 0; i++) control.tick(plan);
        test.assertTrue(
                burst.time() == 1
                        && burst.serial() == 1024
                        && control.snapshot().equals(burst.snapshot()),
                "backlog restore drift");
        Causality.LOGGER.info(
                "burst=512 after first tick={} drained in {} frames", remaining, frames);
        test.succeed();
    }

    static void regions(GameTestHelper test) {
        RegistryAccess.Frozen lookup = test.getLevel().getServer().registryAccess();
        JsonObject profile = TestProgram.profile(lookup);
        profile.getAsJsonArray("entries").add("example:local");
        JsonObject event =
                JsonParser.parseString(
                                """
                                {"scope":{"kind":"region"},"facts":{"done":false},"rules":[{"id":"once","on":"example:touch","when":{"type":"causality:fact","fact":"done","value":false},"then":[{"type":"causality:set","fact":"done","value":true},{"type":"causality:schedule","key":"later","delay":10000,"signal":"example:touch"}]}]}
                                """)
                        .getAsJsonObject();
        Program p = TestProgram.compile(profile, event);
        Ledger ledger = new Ledger();
        for (int x : new int[] {-1, -32, 0, 31, 32})
            ledger.fire(
                    p,
                    new Ledger.Origin(null, "", "minecraft:overworld", x, 0),
                    "example:touch",
                    null);
        ledger.fire(
                p, new Ledger.Origin(null, "", "minecraft:the_end", 0, 0), "example:touch", null);
        test.assertTrue(
                ledger.pending() == 4 && ledger.serial() == 4,
                "negative boundary or dimension collision");
        test.succeed();
    }
}
