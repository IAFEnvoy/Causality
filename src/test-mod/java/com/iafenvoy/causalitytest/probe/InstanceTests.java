package com.iafenvoy.causalitytest.probe;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iafenvoy.causality.data.event.EventInstance;
import com.iafenvoy.causality.runtime.engine.Ledger;
import com.iafenvoy.causality.runtime.engine.Program;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;

import java.util.List;
import java.util.UUID;

/** Public runtime API integration tests. Register instances and instance_due separately. */
public final class InstanceTests {
    private static final Identifier SERIES = Identifier.parse("fixture:instances");
    private static final UUID A = new UUID(0, 101), B = new UUID(0, 102);
    private InstanceTests() {}

    private static JsonObject instance(String action, String key, long edition) {
        JsonObject op = new JsonObject();
        op.addProperty("type", "causality:instance");
        op.addProperty("series", SERIES.toString());
        op.addProperty("action", action);
        op.addProperty("key", key);
        if (edition != 0) op.addProperty("edition", edition);
        return op;
    }
    private static JsonObject participant(String action, String key, long edition, String who, String result) {
        JsonObject op = instance(action, key, edition);
        op.addProperty("participant", who);
        if (result != null) op.addProperty("result", result);
        return op;
    }
    private static JsonObject stage(String key, long edition, String value, boolean actor) {
        JsonObject condition = instance("unused", key, edition);
        condition.remove("action");
        condition.addProperty("type", "causality:stage");
        condition.addProperty("stage", value);
        if (actor) condition.addProperty("participant", "actor");
        return condition;
    }
    private static void rule(JsonArray rules, String name, JsonObject when, JsonObject... effects) {
        JsonObject rule = new JsonObject();
        rule.addProperty("id", name);
        rule.addProperty("on", "fixture:" + name);
        if (when != null) rule.add("when", when);
        JsonArray then = new JsonArray();
        for (JsonObject effect : effects) then.add(effect);
        rule.add("then", then);
        rules.add(rule);
    }
    private static JsonObject open(String key, String delay) {
        JsonObject op = instance("open", key, 0);
        op.addProperty("delay", delay);
        op.addProperty("on_due", "fixture:due");
        return op;
    }
    private static Program plan(GameTestHelper h) {
        JsonObject profile = TestProgram.profile(h.getLevel().getServer().registryAccess());
        profile.getAsJsonArray("entries").add("fixture:instances");
        JsonObject event = JsonParser.parseString("{\"scope\":{\"kind\":\"world\"},\"facts\":{\"rewards\":0},\"rules\":[]}").getAsJsonObject();
        JsonArray rules = event.getAsJsonArray("rules");
        for (String key : List.of("north", "south")) {
            rule(rules, "open_" + key, null, open(key, key.equals("north") ? "3t" : "7t"));
            for (long edition : List.of(1L, 2L)) {
                String suffix = key + "_" + edition;
                rule(rules, "join_" + suffix, null, participant("join", key, edition, "actor", null));
                rule(rules, "settle_" + suffix, null,
                        participant("result", key, edition, "player:" + A, "winner"),
                        participant("result", key, edition, "player:" + B, "runner_up"),
                        instance("finish", key, edition));
                JsonObject reward = JsonParser.parseString("{\"type\":\"causality:add\",\"fact\":\"rewards\",\"amount\":1}").getAsJsonObject();
                rule(rules, "claim_" + suffix, stage(key, edition, "unclaimed", true),
                        participant("claim", key, edition, "actor", null), reward);
                rule(rules, "claim_raw_" + suffix, null, participant("claim", key, edition, "actor", null));
            }
        }
        rule(rules, "due", stage("$due", 0, "active", false),
                participant("result", "$due", 0, "player:" + A, "winner"),
                participant("result", "$due", 0, "player:" + B, "runner_up"),
                instance("finish", "$due", 0));
        rule(rules, "verify_rewards", JsonParser.parseString("{\"type\":\"causality:fact\",\"fact\":\"rewards\",\"value\":6}").getAsJsonObject(),
                JsonParser.parseString("{\"type\":\"causality:add\",\"fact\":\"rewards\",\"amount\":0}").getAsJsonObject());
        return TestProgram.compile(profile, event);
    }
    private static Ledger fresh(Program plan) {
        Ledger ledger = new Ledger();
        ledger.bind("fixture:instances", plan);
        ledger.bootstrap(plan, 42);
        return ledger;
    }
    private static void fire(Ledger ledger, Program plan, String signal, UUID actor) {
        Ledger.Origin origin = actor == null ? Ledger.Origin.WORLD
                : new Ledger.Origin(actor, actor.equals(A) ? "A" : "B", "minecraft:overworld", 0, 0);
        ledger.fire(plan, origin, "fixture:" + signal, null);
    }
    private static EventInstance row(Ledger ledger, String key, long edition) {
        return ledger.instances().stream().filter(e -> e.series().equals(SERIES)
                && e.scope().equals(key) && e.edition() == edition).findFirst().orElseThrow();
    }
    private static void joinBoth(Ledger ledger, Program plan, String key, long edition) {
        for (UUID actor : List.of(A, B)) fire(ledger, plan, "join_" + key + "_" + edition, actor);
    }
    private static void rejected(GameTestHelper h, Ledger ledger, Runnable action, String message) {
        CompoundTag before = ledger.snapshot();
        boolean rejected = false;
        try { action.run(); } catch (IllegalStateException expected) { rejected = true; }
        h.assertTrue(rejected && before.equals(ledger.snapshot()), message);
    }
    private static Ledger restore(GameTestHelper h, Ledger ledger) {
        CompoundTag saved = ledger.snapshot();
        Ledger restored = new Ledger(saved);
        h.assertTrue(restored.snapshot().equals(saved) && restored.instances().equals(ledger.instances()), "restore changed instances/results/claims/reservations");
        return restored;
    }
    public static void instances(GameTestHelper h) {
        Program plan = plan(h);
        Ledger ledger = fresh(plan);
        for (String key : List.of("north", "south")) {
            fire(ledger, plan, "open_" + key, null);
            joinBoth(ledger, plan, key, 1);
        }
        h.assertTrue(row(ledger, "north", 1).active() && row(ledger, "south", 1).active(), "parallel instances");
        Ledger active = ledger;
        rejected(h, ledger, () -> fire(active, plan, "open_north", null), "duplicate open leaked state");
        rejected(h, ledger, () -> fire(active, plan, "claim_raw_north_1", A), "unfinished claim accepted");
        fire(ledger, plan, "settle_north_1", null);
        h.assertTrue(row(ledger, "south", 1).active() && row(ledger, "south", 1).results().values().stream().allMatch(String::isEmpty), "north settlement affected south");
        fire(ledger, plan, "open_north", null);
        joinBoth(ledger, plan, "north", 2);
        fire(ledger, plan, "claim_north_1", A);
        h.assertTrue(row(ledger, "north", 1).claimedBy("player:" + A)
                && !row(ledger, "north", 1).claimedBy("player:" + B)
                && row(ledger, "north", 2).claims().isEmpty() && row(ledger, "north", 2).active(), "claim crossed person or edition");
        ledger = restore(h, ledger);
        Ledger restored = ledger;
        rejected(h, ledger, () -> fire(restored, plan, "claim_raw_north_1", A), "restore allowed duplicate claim");
        CompoundTag beforeDuplicate = ledger.snapshot();
        fire(ledger, plan, "claim_north_1", A);
        h.assertTrue(beforeDuplicate.equals(ledger.snapshot()), "guarded duplicate granted reward");
        fire(ledger, plan, "claim_north_1", B);
        fire(ledger, plan, "settle_north_2", null);
        fire(ledger, plan, "settle_south_1", null);
        for (UUID actor : List.of(A, B)) {
            fire(ledger, plan, "claim_north_2", actor);
            fire(ledger, plan, "claim_south_1", actor);
        }
        h.assertTrue(ledger.instances().stream().filter(e -> e.series().equals(SERIES)).count() == 3, "edition index lost rows");
        for (String key : List.of("north", "south")) {
            for (long edition = 1; edition <= (key.equals("north") ? 2 : 1); edition++) {
                EventInstance e = row(ledger, key, edition);
                h.assertTrue(e.results().get("player:" + A).equals("winner")
                        && e.results().get("player:" + B).equals("runner_up") && e.claims().size() == 2, "per-person per-edition settlement/claims");
            }
        }
        long beforeRewardCheck = ledger.serial();
        fire(ledger, plan, "verify_rewards", null);
        h.assertTrue(ledger.serial() == beforeRewardCheck + 1, "expected exactly six rewards across people and editions");
        ledger = restore(h, ledger);
        h.assertTrue(ledger.instances().stream().filter(e -> e.series().equals(SERIES)).count() == 3, "restored edition index lost rows");
        h.succeed();
    }
    private static void advance(GameTestHelper h, Ledger ledger, Program plan, long tick) {
        for (int attempts = 0; attempts < 200 && ledger.time() < tick; attempts++) ledger.tick(plan);
        h.assertTrue(ledger.time() == tick && ledger.failures() == 0, "deadline boundary did not drain cleanly: " + tick);
    }
    public static void due(GameTestHelper h) {
        Program plan = plan(h);
        Ledger ledger = fresh(plan);
        for (String key : List.of("north", "south")) {
            fire(ledger, plan, "open_" + key, null);
            joinBoth(ledger, plan, key, 1);
        }
        long northDue = row(ledger, "north", 1).due(), southDue = row(ledger, "south", 1).due();
        h.assertTrue(northDue < southDue && row(ledger, "north", 1).signal().equals(row(ledger, "south", 1).signal()), "fixture needs staggered timers sharing on_due");
        ledger = restore(h, ledger);
        advance(h, ledger, plan, northDue);
        h.assertTrue(row(ledger, "north", 1).stage().equals("finished")
                && row(ledger, "north", 1).results().get("player:" + A).equals("winner"), "$due did not settle north");
        h.assertTrue(row(ledger, "south", 1).active() && row(ledger, "south", 1).due() == southDue
                && row(ledger, "south", 1).results().values().stream().allMatch(String::isEmpty), "same on_due prematurely settled south");
        // Reopen north before south expires: south's timer must not resolve the latest north edition.
        fire(ledger, plan, "open_north", null);
        joinBoth(ledger, plan, "north", 2);
        fire(ledger, plan, "claim_north_1", A);
        long reopenedDue = row(ledger, "north", 2).due();
        h.assertTrue(reopenedDue < southDue, "fixture needs reopened north before south");
        ledger = restore(h, ledger);
        advance(h, ledger, plan, reopenedDue);
        h.assertTrue(row(ledger, "north", 2).stage().equals("finished") && row(ledger, "south", 1).active(), "reopened edition timer crossed keys");
        EventInstance northFirst = row(ledger, "north", 1);
        EventInstance northSecond = row(ledger, "north", 2);
        ledger = restore(h, ledger);
        advance(h, ledger, plan, southDue);
        h.assertTrue(row(ledger, "south", 1).stage().equals("finished")
                && row(ledger, "south", 1).results().get("player:" + B).equals("runner_up")
                && row(ledger, "north", 1).equals(northFirst) && row(ledger, "north", 2).equals(northSecond), "$due did not isolate south settlement");
        for (UUID actor : List.of(A, B)) fire(ledger, plan, "claim_south_1", actor);
        ledger = restore(h, ledger);
        h.assertTrue(row(ledger, "south", 1).claims().size() == 2 && ledger.failures() == 0, "due settlement claims/recovery");
        h.succeed();
    }
}
