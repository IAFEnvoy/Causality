package com.iafenvoy.causalitytest;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.iafenvoy.causality.data.calendar.WorldCalendar;
import com.iafenvoy.causality.data.simulation.RegionalPolicy;
import com.iafenvoy.causality.data.world.RegionalEntity;
import com.iafenvoy.causality.data.world.RegionalHistory;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.Identifier;

import java.nio.file.*;
import java.util.*;

/** Standalone main: no mod registration, server, shared tests, or Gradle task. */
public final class RegionalHistoryStandaloneTest {
    private static int checks;
    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }
    private static void rejects(Runnable work) {
        boolean rejected = false;
        try { work.run(); } catch (IllegalArgumentException ex) { rejected = true; }
        check(rejected, "Expected validation failure");
    }
    static void main(String[] args) throws Exception {
        RegionalPolicy policy = RegionalPolicy.CODEC.parse(JsonOps.INSTANCE,
                JsonParser.parseString(Files.readString(Path.of("examples/hist03/regional_history.json")))).getOrThrow();
        Identifier rise = Identifier.parse("example:rise");
        Identifier ban = Identifier.parse("example:ban");
        List<RegionalHistory.Milestone> milestones = List.of(new RegionalHistory.Milestone(500, 3, ban),
                new RegionalHistory.Milestone(0, 1, rise), new RegionalHistory.Milestone(20, 2, rise));
        RegionalHistory history = RegionalHistory.compile(policy, WorldCalendar.DEFAULT, "continent/a", 42, 0, 200, milestones);
        check(history.entities().size() == 4, "All four kinds generated");
        check(history.entities("ruin").size() == 1 && history.entities("person").size() == 1, "Kind queries");
        check(history.entities().stream().allMatch(e -> e.born() >= 0 && e.ended() <= 200 && !e.causes().isEmpty() && e.causes().stream().allMatch(c -> c == 1 || c == 2)), "Sealed global evidence");
        RegionalEntity heir = history.entity("legacy").orElseThrow();
        check(heir.born() >= history.entity("old_school").orElseThrow().ended(), "Inheritance chronology");
        check(history.successors("old_school").contains(heir), "Successor query");
        check(history.between(history.entries().get(0).tick(), history.entries().get(1).tick()).size() == 2, "Inclusive entry query");
        ArrayList<RegionalHistory.Milestone> reversed = new ArrayList<>(milestones); Collections.reverse(reversed);
        check(history.equals(RegionalHistory.compile(policy, WorldCalendar.DEFAULT, "continent/a", 42, 0, 200, reversed)), "Input order determinism");
        check(history.equals(RegionalHistory.compile(policy, WorldCalendar.DEFAULT, "continent/a", 42, 0, 200, milestones)), "Replay determinism");
        check(RegionalHistory.compile(policy, WorldCalendar.DEFAULT, "continent/a", 42, 0, 200, List.of()).entities().isEmpty(), "Missing required global milestone");
        check(RegionalHistory.compile(policy, WorldCalendar.DEFAULT, "continent/a", 42, 0, 200,
                List.of(new RegionalHistory.Milestone(0, 1, rise), new RegionalHistory.Milestone(0, 2, ban))).entities().isEmpty(), "Forbidden milestone");
        RegionalHistory late = RegionalHistory.compile(policy, WorldCalendar.DEFAULT, "continent/a", 42, -100, 200,
                List.of(new RegionalHistory.Milestone(100, 7, rise), new RegionalHistory.Milestone(150, 8, ban)));
        check(!late.entities().isEmpty(), "Global window is populated");
        check(late.entities().stream().allMatch(e -> e.born() >= 100 && e.ended() < 150 && e.causes().equals(List.of(7L))), "Lifetimes respect global window");
        check(!history.equals(RegionalHistory.compile(policy, WorldCalendar.DEFAULT, "continent/a", 43, 0, 200, milestones)), "Seed separates results");
        check(!history.equals(RegionalHistory.compile(policy, WorldCalendar.DEFAULT, "continent/b", 42, 0, 200, milestones)), "Region separates results");
        ArrayList<String> mutableNames = new ArrayList<>(List.of("frozen"));
        RegionalPolicy frozenPolicy = new RegionalPolicy("1t", mutableNames, Map.of(), 2);
        mutableNames.clear();
        check(frozenPolicy.choices().equals(List.of("frozen")), "Policy copies caller lists");
        JsonElement encoded = RegionalHistory.CODEC.encodeStart(JsonOps.INSTANCE, history).getOrThrow();
        check(RegionalHistory.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow().equals(history), "Snapshot roundtrip");
        check(RegionalPolicy.CODEC.parse(JsonOps.INSTANCE, RegionalPolicy.CODEC.encodeStart(JsonOps.INSTANCE, policy).getOrThrow()).getOrThrow().equals(policy), "Policy roundtrip");
        check(RegionalHistory.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("{\"discovered\":0,\"entries\":[]}")).getOrThrow().entities().isEmpty(), "Old snapshot compatible");
        RegionalPolicy old = new RegionalPolicy("1t", List.of("old"), Map.of(), 2);
        check(new RegionalHistory(0, List.of()).entities().isEmpty(), "Old constructor compatible");
        check(RegionalHistory.compile(old, WorldCalendar.DEFAULT, "a", 1, 0, 1_000_000, List.of()).entries().size() == 2, "Bounded ancient history");
        check(RegionalHistory.compile(old, WorldCalendar.DEFAULT, "a", 1, 0, 0, List.of()).entries().isEmpty(), "Empty interval");
        rejects(() -> RegionalHistory.compile(old, WorldCalendar.DEFAULT, "a", 1, 1, 0, List.of()));
        rejects(() -> new RegionalPolicy("0t", List.of("x"), Map.of(), 1));
        rejects(() -> new RegionalPolicy("1t", List.of(), Map.of(), 1));
        rejects(() -> new RegionalPolicy("1t", List.of("x"), Map.of(), 0));
        rejects(() -> new RegionalPolicy.Entity("x", "person", List.of("x"), "1t", List.of(rise), List.of(rise), Optional.empty()));
        rejects(() -> new RegionalPolicy("1t", List.of("x"), Map.of(), 1, List.of(new RegionalPolicy.Entity("x", "person", List.of("x"), "1t", List.of(), List.of(), Optional.of("missing")))));
        try { history.entities().clear(); throw new AssertionError("Mutable entities"); } catch (UnsupportedOperationException expected) { checks++; }
        rejects(() -> new RegionalHistory(0, List.of(), List.of(new RegionalEntity("x", "person", "x", 0, 1, Optional.empty(), List.of()))));
        check(RegionalPolicy.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("{\"every\":\"1t\",\"choices\":[\"x\"]}")).getOrThrow().entities().isEmpty(), "Old policy JSON compatible");
        check(RegionalHistory.compile(new RegionalPolicy("1t", List.of("x"), Map.of(), 1), WorldCalendar.DEFAULT, "a", 1, 0, 100, List.of()).entries().getFirst().tick() == 100, "One sample uses last boundary");
        System.out.println("HIST-03 PASS: " + checks + " checks");
        if (args.length > 0) Files.writeString(Path.of(args[0]), encoded.toString());
        System.out.println("Entities: " + history.entities().stream().map(e -> e.id() + "[" + e.born() + "," + e.ended() + "]").toList());
    }
}
