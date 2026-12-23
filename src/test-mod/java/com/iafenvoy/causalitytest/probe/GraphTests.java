package com.iafenvoy.causalitytest.probe;

import com.google.gson.JsonParser;
import com.google.gson.JsonObject;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import java.nio.file.Path;
import java.nio.file.Files;
import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.runtime.GraphExport;
import com.iafenvoy.causality.runtime.Ledger;
import com.iafenvoy.causality.runtime.Program;

import net.minecraft.gametest.framework.*;
import net.minecraft.resources.Identifier;

import java.util.*;

final class GraphTests {
    static void hundred(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var plan = Program.load(server.registryAccess(), Identifier.parse("example:hundred"));
        var ledger = new Ledger();
        ledger.bind("example:hundred", plan.version());
        ledger.bootstrap(plan, 42);
        var replay = new Ledger();
        replay.bind("example:hundred", plan.version());
        replay.bootstrap(plan, 42);
        test.assertTrue(ledger.snapshot().equals(replay.snapshot()), "history replay drift");
        var other = new Ledger();
        other.bind("example:hundred", plan.version());
        other.bootstrap(plan, 43);
        test.assertTrue(
                other.serial() == 100 && other.pending() == 0, "alternate history incomplete");
        boolean different = false;
        for (int i = 1; i <= 100; i++)
            if (!ledger.trace(i).equals(other.trace(i))) different = true;
        test.assertTrue(different, "seed did not change history");
        try {
            var file =
                    GraphExport.write(
                            ledger.snapshot(),
                            "Delta",
                            server.getServerDirectory().resolve("complex-graphs"));
            var nodes =
                    JsonParser.parseString(java.nio.file.Files.readString(file))
                            .getAsJsonObject()
                            .getAsJsonArray("nodes");
            test.assertTrue(
                    nodes.size() == 100 && ledger.pending() == 0, "expected 100 settled nodes");
            Map<String, Long> ticks = new HashMap<>();
            int chapters = 0, delayed = 0, facts = 0;
            for (var element : nodes) {
                var node = element.getAsJsonObject();
                long tick = node.get("tick").getAsLong();
                if (node.get("kind").getAsString().equals("chapter")) chapters++;
                for (var edge : node.getAsJsonArray("incoming")) {
                    var link = edge.getAsJsonObject();
                    Long from = ticks.get(link.get("from").getAsString());
                    test.assertTrue(from != null && from <= tick, "missing or future source");
                    if (link.get("type").getAsString().equals("fact")) facts++;
                    else if (from < tick) delayed++;
                }
                ticks.put(node.get("id").getAsString(), tick);
            }
            test.assertTrue(
                    ticks.size() == 100 && chapters == 10 && delayed == 30 && facts > 30,
                    "incomplete causal graph");
            Causality.LOGGER.info("Hundred graph {}", file);
        } catch (java.io.IOException ex) {
            throw new java.io.UncheckedIOException(ex);
        }
        test.succeed();
    }

    static void export(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var p = Program.load(server.registryAccess(), Identifier.parse("example:cup"));
        var ledger = new Ledger();
        ledger.bind("example:cup", p.version());
        ledger.bootstrap(p, 42);
        ledger.fire(
                p,
                new Ledger.Origin(new UUID(0, 3), "River", "minecraft:overworld", 0, 0),
                "example:enter",
                null);
        var before = ledger.snapshot();
        try {
            var file =
                    GraphExport.write(
                            before, "Demo", server.getServerDirectory().resolve("export-tests"));
            var json =
                    JsonParser.parseString(java.nio.file.Files.readString(file)).getAsJsonObject();
            var nodes = json.getAsJsonArray("nodes");
            test.assertTrue(
                    nodes.size() == ledger.serial() + 1
                            && java.nio.file.Files.size(file.resolveSibling("viewer.html")) > 1000,
                    "missing graph files");
            test.assertTrue(
                    nodes.get(4).getAsJsonObject().getAsJsonArray("incoming").size() == 2,
                    "trigger and fact edges");
            test.assertTrue(
                    nodes.get(5).getAsJsonObject().get("kind").getAsString().equals("pending"),
                    "missing timer");
            test.assertTrue(ledger.snapshot().equals(before), "export mutated ledger");
            var root = java.nio.file.Files.createTempDirectory(file.getParent().getParent(), "failure-");
            var broken = before.copy();
            broken.putLong("serial", ledger.serial() + 1);
            try {
                GraphExport.write(broken, "Incomplete", root);
                test.fail("Export accepted missing event");
            } catch (java.io.IOException expected) {
                test.assertTrue(expected.getMessage().startsWith("Missing event"), "Lost export failure reason");
            }
            java.nio.file.Files.delete(root); // Must be empty after a failed write.
            test.assertTrue(java.nio.file.Files.exists(file), "Prior export removed");
            provenance(server.getServerDirectory().resolve("export-tests"));
            Causality.LOGGER.info("Graph sample {}", file.toAbsolutePath());
        } catch (java.io.IOException ex) {
            throw new java.io.UncheckedIOException(ex);
        }
        test.succeed();
    }
    /** Also runnable directly with java, without a server or a Gradle invocation. */
    public static void main(String[] args) throws Exception {
        Path root = args.length == 0 ? Files.createTempDirectory("causality-cause01-") : Path.of(args[0]);
        provenance(root);
        System.out.println("CAUSE-01 PASS: lifecycle, failures, objects, instances, relations, legacy and immutable export; " + root);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static CompoundTag timer(String key, String action, long source, long previous, long tick) {
        var row = new CompoundTag();
        row.putString("key", key); row.putString("action", action);
        row.putLong("source", source); row.putLong("previous", previous);
        row.putLong("tick", tick); row.putLong("due", 100);
        row.putString("signal", "example:arrive");
        return row;
    }

    private static JsonObject graph(CompoundTag snapshot, Path root) throws java.io.IOException {
        Path file = GraphExport.write(snapshot, "CAUSE-01 <script>", root);
        require(Files.size(file.resolveSibling("viewer.html")) > 1000, "Viewer not copied");
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
    }

    private static void provenance(Path root) throws java.io.IOException {
        var snapshot = new CompoundTag();
        snapshot.putLong("serial", 5); snapshot.putLong("clock", 50);
        for (int id = 1; id <= 5; id++) {
            var event = new CompoundTag(); event.putLong("tick", id * 10L);
            event.putString("rule", "example:event_" + id);
            event.putString("objects", "a,b");
            snapshot.put("event_" + id, event);
        }
        var history = new ListTag();
        history.add(timer("alarm", "schedule", 1, 0, 10));
        history.add(timer("alarm", "replace", 2, 1, 20));
        history.add(timer("alarm", "cancel", 3, 2, 30));
        history.add(timer("alarm", "schedule", 3, 0, 30));
        history.add(timer("alarm", "execute", 4, 3, 40));
        for (String action : List.of("fail", "retry", "discard", "retired", "unmatched"))
            history.add(timer("failed", action, 0, 2, 45));
        // References beyond JS's safe integer range must retain exact decimal IDs, without phantom nodes.
        history.add(timer("external", "schedule", 9007199254740993L, 0, 50));
        snapshot.put("timerHistory", history);
        var original = new CompoundTag(); original.putLong("parent", 2); original.putLong("due", 44);
        original.putString("signal", "example:broken"); original.putString("dimension", "minecraft:overworld");
        var jobs = new CompoundTag(); jobs.put("pending", original.copy()); snapshot.put("jobs", jobs);
        var failures = new ListTag(); var failure = new CompoundTag();
        failure.putLong("id", 23); failure.putString("key", "failed"); failure.put("original", original);
        failure.putLong("tick", 45); failure.putString("reason", "IllegalStateException: <script> & failed");
        failure.putInt("retries", 2); failure.putBoolean("stale", true); failures.add(failure);
        snapshot.put("failedJobs", failures);
        var objects = new CompoundTag(); var object = new CompoundTag();
        object.putString("name", "Founder <script>"); object.putString("type", "example:sect");
        object.putLong("origin", 1); object.putLong("version", 3); object.putLong("endEvent", 5);
        object.putLong("born", 10); object.putLong("death", 50);
        var updated = new CompoundTag(); updated.putLong("wealth", 20); object.put("updated", updated);
        objects.put("a", object);
        var child = new CompoundTag(); child.putString("name", "Successor"); child.putString("parent", "a");
        child.putLong("origin", 2); child.putLong("version", 4); objects.put("b", child);
        snapshot.put("objects", objects);
        var instances = new CompoundTag(); var instance = new CompoundTag();
        instance.putString("series", "example:tournament"); instance.putLong("edition", 1);
        instance.putString("host", "a"); instance.putString("stage", "finished");
        instance.putLong("source", 2); instance.putLong("updated", 4);
        var results = new CompoundTag(); results.putString("b", "winner"); instance.put("results", results);
        instances.put("example:tournament/1", instance); snapshot.put("editions", instances);
        var relations = new ListTag(); var relation = new CompoundTag();
        relation.putString("kind", "example:ally"); relation.putString("from", "a"); relation.putString("to", "b");
        relation.putLong("start", 20); relation.putLong("end", 50);
        relation.putLong("openedBy", 2); relation.putLong("closedBy", 5); relation.putBoolean("mutual", true);
        relations.add(relation);
        var natural = relation.copy(); natural.putLong("closedBy", 0); natural.putLong("end", 45); relations.add(natural);
        snapshot.put("links", relations);
        var before = snapshot.copy();
        JsonObject json = graph(snapshot, root);
        require(snapshot.equals(before), "Export modified snapshot");
        require(json.equals(graph(snapshot, root)), "Repeated export changed evidence ordering");
        var nodes = json.getAsJsonArray("nodes");
        require(nodes.size() == 6, "Supplementary records changed original node count");
        require(nodes.asList().stream().filter(n -> !n.getAsJsonObject().get("kind").getAsString().equals("pending")).count() == 5,
                "Changed journal node count");
        var records = json.getAsJsonObject("provenance");
        require(records.getAsJsonArray("timers").size() == 11, "Lost timer actions");
        require(records.getAsJsonArray("timers").get(10).getAsJsonObject().get("source").getAsString().equals("9007199254740993"), "Rounded event ID");
        var f = records.getAsJsonArray("failures").get(0).getAsJsonObject();
        require(f.get("failureId").getAsString().equals("23") && f.get("retries").getAsInt() == 2
                && f.get("reason").getAsString().contains("<script>") && f.get("stale").getAsBoolean()
                && f.getAsJsonObject("original").get("parent").getAsString().equals("2"), "Lost failure details");
        require(records.getAsJsonArray("objects").size() == 2 && records.getAsJsonArray("instances").size() == 1
                && records.getAsJsonArray("relations").size() == 2, "Missing object/instance/relation records");
        require(records.getAsJsonArray("objects").get(0).getAsJsonObject().getAsJsonObject("updated").get("wealth").getAsLong() == 20, "Attribute tick was treated as an event");
        require(records.getAsJsonArray("instances").get(0).getAsJsonObject().getAsJsonObject("results").get("b").getAsString().equals("winner"), "Lost instance results");
        require(records.getAsJsonArray("relations").get(1).getAsJsonObject().get("closedBy").getAsString().equals("0"), "Natural expiry invented an event");
        Set<String> actions = new HashSet<>();
        for (var element : json.getAsJsonArray("causalLinks")) {
            var edge = element.getAsJsonObject(); long from = edge.get("from").getAsLong(), to = edge.get("to").getAsLong();
            require(from > 0 && from < to && to <= 5, "Invalid supplementary event reference");
            actions.add(edge.get("type").getAsString() + ":" + edge.get("action").getAsString());
        }
        require(actions.containsAll(Set.of("timer:replace", "timer:cancel", "timer:execute", "object:update", "object:retire", "object:inherit", "instance:transition", "relation:close")), "Missing provenance edges");
        var eventTwo = nodes.get(1).getAsJsonObject().getAsJsonArray("provenance");
        Set<String> types = new HashSet<>(); for (var element : eventTwo) types.add(element.getAsJsonObject().get("type").getAsString());
        require(types.containsAll(Set.of("timers", "failures", "objects", "instances", "relations")), "Records not associated with corresponding event");
        var legacy = snapshot.copy();
        for (String key : List.of("timerHistory", "failedJobs", "objects", "editions", "links")) legacy.remove(key);
        var old = graph(legacy, root);
        require(old.getAsJsonArray("nodes").size() == 6 && old.getAsJsonArray("causalLinks").isEmpty(), "Legacy export failed");
        for (var section : old.getAsJsonObject("provenance").entrySet()) require(section.getValue().getAsJsonArray().isEmpty(), "Unexpected legacy evidence");
        var orphan = new CompoundTag();
        var orphanHistory = new ListTag(); orphanHistory.add(timer("orphan", "fail", 0, 0, 1));
        orphan.put("timerHistory", orphanHistory);
        var empty = graph(orphan, root);
        require(empty.getAsJsonArray("nodes").isEmpty() && empty.getAsJsonArray("causalLinks").isEmpty()
                && empty.getAsJsonObject("provenance").getAsJsonArray("timers").size() == 1,
                "Failure without a journal event must remain queryable without creating nodes");
    }

}
