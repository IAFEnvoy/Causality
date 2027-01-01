package com.iafenvoy.causalitytest.probe;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iafenvoy.causality.api.HistoryPage;
import com.iafenvoy.causality.data.event.EventInstance;
import com.iafenvoy.causality.runtime.engine.Ledger;
import com.iafenvoy.causality.runtime.engine.Program;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;

import com.iafenvoy.causality.api.CausalityEvents.*;
import java.util.Map;
import java.util.Set;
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
        profile.add("choices", JsonParser.parseString("[\"fixture:join_north_1\"]"));
        profile.add("inputs", JsonParser.parseString("""
                {"fixture:renew":{"house":"string"},"fixture:settle_north_1":{"count":"int","occurred":"long","name":"string","ok":"boolean"}}
                """));
        JsonObject event = JsonParser.parseString("{\"scope\":{\"kind\":\"world\"},\"facts\":{\"rewards\":0},\"rules\":[]}").getAsJsonObject();
        JsonArray rules = event.getAsJsonArray("rules");
        rule(rules, "renew", null, instance("open", "$input.house", 0), instance("finish", "$input.house", 0));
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
    private static Request renew(String house, long edition) {
        return new Request(SERIES, SERIES, house, Identifier.parse("fixture:renew"), "npc:doctor",
                edition, edition == 0 ? "absent" : "finished", house + edition, Map.of("house", house));
    }

    private static void verifySettlement(GameTestHelper h, Program plan) {
        Ledger ledger = fresh(plan);
        Identifier id = Identifier.parse("fixture:economy");
        Identifier clues = Identifier.parse("fixture:clues");
        Ledger ordered = fresh(plan);
        ordered.registerParticipant(clues, Set.of(id), (start, water, end) -> {
            h.assertTrue(ordered.settlement().participants().get(id) == end, "dependency unfinished");
            return end;
        });
        try {
            ordered.skip(3);
            h.fail("missing dependency accepted");
        } catch (IllegalStateException expected) {
            h.assertTrue(!ordered.skipping(), "invalid skip changed clock");
        }
        try {
            ordered.registerParticipant(id, Set.of(clues), (start, water, end) -> end);
            h.fail("cycle accepted");
        } catch (IllegalArgumentException expected) {
            h.assertTrue(!ordered.skipping(), "cycle changed clock");
        }
        ordered.registerParticipant(id, (start, water, end) -> water + 1);
        ordered.skip(3);
        for (int i = 0; i < 12 && ordered.time() < 3; i++) ordered.tick(plan);
        ordered.tick(plan);
        CompoundTag checkpoint = ordered.snapshot();
        Ledger restored = new Ledger(checkpoint);
        restored.registerParticipant(clues, Set.of(id), (start, water, end) -> end);
        h.assertTrue(restored.pendingSettlement().orElseThrow().equals(id), "missing provider not visible");
        restored.tick(plan);
        h.assertTrue(restored.settlement().blocked().orElseThrow().equals(id), "missing provider ignored");
        restored.registerParticipant(id, (start, water, end) -> water + 1);
        for (int i = 0; i < 3; i++) restored.tick(plan);
        h.assertTrue(!restored.skipping() && restored.time() == 3, "late registration did not resume");
        Ledger rewind = new Ledger(checkpoint);
        h.assertTrue(rewind.skipping() && rewind.settlement().participants().get(id) == 1L
                && rewind.settlement().participants().get(clues) == 0L, "future progress leaked into checkpoint");
        for (int i = 0; i < 12 && ordered.skipping(); i++) ordered.tick(plan);
        h.assertTrue(!ordered.skipping() && ordered.time() == 3, "ordered settlement stuck");
        ledger.registerParticipant(id, (start, water, end) -> water + 1);
        ledger.skip(3);
        for (int i = 0; i < 10 && ledger.time() < 3; i++) ledger.tick(plan);
        ledger.tick(plan);
        h.assertTrue(ledger.skipping() && ledger.settlement().settledThrough() == 1
                && ledger.submit(plan, renew("east", 0), null).status() == Status.BUSY, "settlement fence");
        Ledger saved = new Ledger(ledger.snapshot());
        h.assertTrue(ledger.cancelSkip() && ledger.skipping(), "cancel discarded pending work");
        ledger.tick(plan);
        ledger.tick(plan);
        h.assertTrue(!ledger.skipping() && ledger.time() == 3, "cancel advanced past target");
        saved.registerParticipant(id, (start, water, end) -> {
            h.assertTrue(water == 1 && start == 0 && end == 3, "lost batch watermark");
            h.assertTrue(saved.submit(plan, renew("east", 0), null).status() == Status.ACCEPTED, "participant submission");
            return end;
        });
        saved.registerParticipant(Identifier.parse("fixture:trade"), (start, water, end) -> end);
        saved.tick(plan);
        h.assertTrue(saved.skipping() && saved.time() == 3, "second participant skipped");
        saved.tick(plan);
        h.assertTrue(!saved.skipping() && saved.time() == 3, "joint settlement");
        h.assertTrue(saved.submit(plan, renew("west", 0), null).status() == Status.ACCEPTED
                && saved.submit(plan, renew("east", 1), null).status() == Status.ACCEPTED
                && saved.submit(plan, renew("east", 0), null).status() == Status.DUPLICATE
                && saved.instance(SERIES, "east", 0).orElseThrow().edition() == 2
                && saved.instance(SERIES, "west", 0).orElseThrow().edition() == 1, "scoped repeat");
    }

    private static void verifyReceipts(GameTestHelper h, Program plan, Ledger ledger) {
        Identifier id = Identifier.parse("fixture:settle_north_1");
        Request request = new Request(SERIES, SERIES, "north", id, "npc:doctor", 1, "open", "unique", Map.of("count", 1, "occurred", -30L, "name", "s:1", "ok", true));
        CompoundTag before = ledger.snapshot();
        Ledger standalone = fresh(plan);
        fire(standalone, plan, "open_north", null);
        Request join = new Request(SERIES, SERIES, "north", Identifier.parse("fixture:join_north_1"),
                "player:" + A, 1, "open", "join", Map.of());
        h.assertTrue(standalone.submit(plan, join, null).status() == Status.ACCEPTED
                && row(standalone, "north", 1).results().containsKey("player:" + A), "choice and actor");
        standalone.skip(10);
        h.assertTrue(standalone.session().skipping() && standalone.session().entryTick() == 0
                && standalone.submit(plan, request, null).status() == Status.BUSY, "skip input fence");
        Page filtered = ledger.committed(0, 1, Set.of(Identifier.parse("fixture:missing")));
        h.assertTrue(filtered.entries().isEmpty() && filtered.nextCursor() > 0, "filtered cursor");
        h.assertTrue(ledger.committed(0, 1, Set.of()).nextCursor() == 1, "same tick paging");
        Request wrong = new Request(SERIES, SERIES, "north", id, "npc:doctor", 1, "open", "unique", Map.of("count", "1", "occurred", -30L, "name", "s:1", "ok", true));
        h.assertTrue(ledger.submit(plan, wrong, null).status() == Status.REJECTED, "type");
        Request other = new Request(SERIES, SERIES, "south", id, "npc:doctor", 1, "open", "unique", request.facts());
        h.assertTrue(ledger.submit(plan, other, null).status() == Status.REJECTED, "scope");
        ledger.explain(plan, Ledger.Origin.WORLD, id.toString(), null);
        h.assertTrue(ledger.snapshot().equals(before), "preview/rejection must not commit");
        long cursor = ledger.committed(0, 32, Set.of()).nextCursor();
        Response result = ledger.submit(plan, request, null);
        h.assertTrue(result.status() == Status.ACCEPTED, "submit " + result);
        ledger = restore(h, ledger);
        HistoryPage.Fact fact = ledger.historicalFact(result.receipt().orElseThrow().eventId()).orElseThrow();
        h.assertTrue(fact.occurredTick() == -30 && fact.committedTick() == result.receipt().orElseThrow().tick()
                && fact.facts().equals(request.facts()) && new Ledger(before).historicalFact(fact.eventId()).isEmpty(),
                "dual time or typed payload");
        Response replay = ledger.submit(plan, request, null);
        h.assertTrue(replay.status() == Status.DUPLICATE && replay.receipt().equals(result.receipt()), "receipt recovery");
        h.assertTrue(ledger.submit(plan, other, null).status() == Status.REJECTED, "request reuse");
        Request stale = new Request(SERIES, SERIES, "north", id, "npc:doctor", 1, "open", "new", request.facts());
        h.assertTrue(ledger.submit(plan, stale, null).status() == Status.STALE, "race");
        Page page = ledger.committed(cursor, 1, Set.of(SERIES));
        Entry item = page.entries().getFirst();
        h.assertTrue(!page.gap() && item.eventId() == result.receipt().orElseThrow().eventId()
                && item.actors().contains("npc:doctor") && item.results().size() == 2
                && item.tick() == ledger.effectiveTick(SERIES, "north", 1, "finished").orElseThrow()
                && item.tick() < row(ledger, "north", 1).due(), "early finish");
        h.assertTrue(ledger.committed(page.nextCursor(), 1, Set.of()).entries().isEmpty(), "duplicate row");
        Ledger reverted = new Ledger(before);
        h.assertTrue(reverted.committed(page.nextCursor(), 1, Set.of()).gap()
                && reverted.effectiveTick(SERIES, "north", 1, "finished").isEmpty()
                && reverted.submit(plan, request, null).status() == Status.ACCEPTED, "snapshot rewind");
    }

    public static void instances(GameTestHelper h) {
        Program plan = plan(h);
        Ledger ledger = fresh(plan);
        for (String key : List.of("north", "south")) {
            fire(ledger, plan, "open_" + key, null);
            joinBoth(ledger, plan, key, 1);
        }
        h.assertTrue(row(ledger, "north", 1).active() && row(ledger, "south", 1).active(), "parallel instances");
        verifyReceipts(h, plan, restore(h, ledger));
        verifySettlement(h, plan);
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
        h.assertTrue(ledger.effectiveTick(SERIES, "north", 1, "finished").orElseThrow() == northDue
                && ledger.effectiveTick(SERIES, "north", 2, "finished").orElseThrow() == reopenedDue,
                "claim or reopen changed the original settlement");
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
