package com.iafenvoy.causality.runtime.engine;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iafenvoy.causality.data.calendar.WorldCalendar;
import com.iafenvoy.causality.data.event.EventInstance;
import com.iafenvoy.causality.data.event.condition.LinkedCondition;
import com.iafenvoy.causality.data.event.effect.InstanceEffect;
import com.iafenvoy.causality.data.event.effect.LinkEffect;
import com.iafenvoy.causality.data.world.Relation;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.Identifier;

import java.lang.reflect.Field;
import java.util.*;

/** Independent entry points; no existing test registration or datapack is changed. */
public final class EventStoreTests {
    private static final Identifier SERIES = Identifier.parse("test:parallel");
    private static final Identifier KIND = Identifier.parse("test:ally");
    private EventStoreTests() {}
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    private static void rejects(Runnable action, String message) {
        try { action.run(); } catch (IllegalStateException expected) { return; }
        throw new AssertionError(message);
    }
    private static EventInstance row(String scope, long edition, long source) {
        return new EventInstance(SERIES, edition, "", "finished", 10, "", source, source,
                false, scope, Map.of("player:a", "winner", "player:b", "runner_up"), Set.of("player:a"));
    }
    private static void put(ObjectStore store, EventInstance row) {
        store.editions.put(row.key(), row);
        store.index(row);
    }
    private static void link(ObjectStore store, Relation row) {
        int id = store.links.size();
        store.links.add(row);
        store.index(id, row);
    }
    static void main(String[] args) {
        // Direct store transitions only use the calendar, not registered game content.
        run(new Program(null, Map.of(), Map.of(), "test", null, null, Map.of(), Set.of(),
                false, WorldCalendar.DEFAULT, List.of(), 0, null, null, Map.of()));
        System.out.println("PASS event store: codecs, indexes, transitions, claims and reservations");
    }
    public static void run() {
        ObjectStore store = new ObjectStore();
        put(store, row("north", 1, 1));
        put(store, row("south", 1, 2));
        put(store, row("north", 2, 3));
        put(store, row("", 1, 4));
        link(store, new Relation(KIND, "a", "b", true, 3, 5, 10, 1, 0));
        link(store, new Relation(KIND, "b", "a", false, 8, 10, Long.MAX_VALUE, 2, 0));
        link(store, new Relation(KIND, "x", "y", false, 1, 0, Long.MAX_VALUE, 3, 0));
        JsonElement json = ObjectStore.CODEC.codec().encodeStart(JsonOps.INSTANCE, store).getOrThrow();
        ObjectStore restored = ObjectStore.CODEC.codec().parse(JsonOps.INSTANCE, json).getOrThrow();
        check(restored.editions.equals(store.editions), "edition/result/claim round trip");
        check(restored.instances(SERIES).size() == 4, "series index rebuilt");
        check(restored.lanes.get(EventInstance.lane(SERIES, "north")).edition() == 2, "latest per lane");
        check(restored.lanes.get(EventInstance.lane(SERIES, "south")).edition() == 1, "parallel lane");
        check(restored.relationHistory("a").size() == 2, "incident index");
        check(restored.relations("a", 5).size() == 1, "inclusive interval start");
        check(restored.relations("a", 10).size() == 1, "exclusive interval end");
        check(restored.pairIndex.get(new ObjectStore.RelationKey(KIND, "b", "a")).size() == 2, "mutual reverse index");
        check(row("north", 1, 1).claimedBy("player:a") && !row("north", 1, 1).claimedBy("player:b"), "claims isolated by participant");
        JsonObject legacy = EventInstance.CODEC.encodeStart(JsonOps.INSTANCE,
                new EventInstance(SERIES, 1, "", "finished", 0, "", 1, 1, false)).getOrThrow().getAsJsonObject();
        legacy.remove("scope"); legacy.remove("results"); legacy.remove("claims");
        EventInstance old = EventInstance.CODEC.parse(JsonOps.INSTANCE, legacy).getOrThrow();
        check(old.scope().isEmpty() && old.results().isEmpty() && old.key().equals(SERIES + "/1"), "legacy compatibility");
        check(InstanceEffect.CODEC.codec().parse(JsonOps.INSTANCE,
                JsonParser.parseString("{\"series\":\"test:parallel\",\"action\":\"open\"}")).getOrThrow().key().isEmpty(), "old transition defaults");
    }
    private static Turn turn(Program plan, ObjectStore store) {
        Turn turn = new Turn(plan, Ledger.Origin.WORLD, 1, 0, 1, k -> null, null);
        turn.objects.bind(store);
        // Direct operation tests intentionally bypass rule dispatch; initialise its trace accumulator.
        try {
            Field field = Turn.class.getDeclaredField("detail");
            field.setAccessible(true);
            field.set(turn, new StringJoiner(", "));
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        return turn;
    }
    private static InstanceEffect op(String action, String key, long edition, String participant, String result) {
        return new InstanceEffect(SERIES, action, "open", Optional.empty(),
                action.equals("open") ? Optional.of("1d") : Optional.empty(),
                action.equals("open") ? Optional.of(Identifier.parse("test:due")) : Optional.empty(),
                key, edition, Optional.ofNullable(participant), Optional.ofNullable(result));
    }
    /** Supply any compiled fixture Program with a calendar; runs without a server or player. */
    public static void run(Program plan) {
        run();
        ObjectStore store = new ObjectStore();
        Turn first = turn(plan, store);
        first.world.transition(op("open", "north", 0, null, null));
        first.world.transition(op("open", "south", 0, null, null));
        check(first.timers.size() == 2, "independent reservations");
        rejects(() -> first.world.transition(op("open", "north", 0, null, null)), "same lane reopened while active");
        String a = "player:00000000-0000-0000-0000-000000000001";
        String b = "player:00000000-0000-0000-0000-000000000002";
        for (String participant : List.of(a,b)) {
            first.world.transition(op("join", "north", 1, participant, null));
            first.world.transition(op("result", "north", 1, participant, "winner"));
        }
        first.world.transition(op("finish", "north", 1, null, null));
        first.world.transition(op("open", "north", 0, null, null));
        Map<String, Turn.Timer> timers = Map.copyOf(first.timers);
        first.world.transition(op("claim", "north", 1, a, null));
        check(first.timers.equals(timers), "old edition claim leaves reservations intact");
        rejects(() -> first.world.transition(op("claim", "north", 1, a, null)), "duplicate claim accepted");
        first.world.transition(op("claim", "north", 1, b, null));
        check(first.world.current(SERIES, "north", 0).edition() == 2, "old edition save changed latest");
        check(store.editions.isEmpty(), "transaction leaked before commit");
        first.world.commit();
        ObjectStore restored = ObjectStore.CODEC.codec().parse(JsonOps.INSTANCE,
                ObjectStore.CODEC.codec().encodeStart(JsonOps.INSTANCE, store).getOrThrow()).getOrThrow();
        Turn second = turn(plan, restored);
        check(second.world.current(SERIES, "north", 1).claims().size() == 2, "claims lost on reload");
        check(second.world.current(SERIES, "south", 0).active(), "other lane affected");
        rejects(() -> second.world.transition(op("claim", "north", 1, b, null)), "reload allowed duplicate claim");
        ObjectStore.Row ra = new ObjectStore.Row(); ra.version = 1;
        ObjectStore.Row rb = new ObjectStore.Row(); rb.version = 2;
        restored.rows.put("a", ra); restored.rows.put("b", rb);
        second.world.link(new LinkEffect(KIND, "a", "b", true, 7, Optional.empty(), false));
        check(second.world.linked(new LinkedCondition(KIND, "b", "a", 7)), "overlay mutual lookup");
        second.world.commit();
        Turn closing = turn(plan, restored);
        closing.world.link(new LinkEffect(KIND, "a", "b", false, 0, Optional.empty(), true));
        check(!closing.world.linked(new LinkedCondition(KIND, "b", "a", 0)), "closed overlay lookup");
        check(restored.relations("a", 0).size() == 1, "uncommitted relation close leaked");
        closing.world.commit();
        check(restored.relations("a", 0).isEmpty() && restored.relationHistory("a").size() == 1, "relation close/history index");
        Turn postponed = turn(plan, restored);
        postponed.world.transition(new InstanceEffect(SERIES, "postpone", "open", Optional.empty(),
                Optional.of("2d"), Optional.empty(), "south", 0, Optional.empty(), Optional.empty()));
        check(postponed.timers.size() == 1 && postponed.timers.keySet().iterator().next().contains("south"), "postpone crosses lanes");
        Turn rejected = turn(plan, restored);
        rejected.world.transition(op("cancel", "south", 0, null, null));
        check(restored.lanes.get(EventInstance.lane(SERIES, "south")).active(), "uncommitted cancellation leaked");
    }
}
