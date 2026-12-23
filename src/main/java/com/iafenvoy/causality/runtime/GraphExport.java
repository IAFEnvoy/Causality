package com.iafenvoy.causality.runtime;

import com.google.gson.stream.JsonWriter;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.WorldCalendar;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Capture once on the game thread. Only the private copy is visited by the writer.
 */
public final class GraphExport implements AutoCloseable {
    private static final Gson JSON = new Gson();
    private static final String PREFIX = "commands.causality.export.";
    private ExecutorService writer;
    private Future<?> running;

    public int start(CommandSourceStack source) {
        if (this.running != null && !this.running.isDone()) {
            source.sendFailure(Component.translatable(PREFIX + "busy"));
            return 0;
        }
        MinecraftServer server = ServerRuntime.server();
        CompoundTag snapshot = Ledger.get().exportCopy();
        Path root = server.getServerDirectory().resolve("causality-exports");
        String world = server.getWorldData().getLevelName();
        if (this.writer == null)
            this.writer = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("causality-export").factory());
        source.sendSuccess(() -> Component.translatable(PREFIX + "started"), false);
        this.running = this.writer.submit(() -> {
            try {
                Path path = write(snapshot, world, root).toAbsolutePath().normalize();
                Causality.LOGGER.info("Event graph: {}", path);
                server.execute(() -> source.sendSuccess(() -> Component.translatable(PREFIX + "done", path.toString()), false));
            } catch (Exception ex) {
                Causality.LOGGER.error("Graph export failed", ex);
                server.execute(() -> source.sendFailure(Component.translatable(PREFIX + "failed")));
            }
        });
        return 1;
    }

    @Override
    public void close() {
        if (this.writer != null) this.writer.close();
        this.writer = null;
        this.running = null;
    }

    public static Path write(CompoundTag snapshot, String world, Path root) throws IOException {
        Files.createDirectories(root);
        String stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(LocalDateTime.now());
        Path folder = Files.createTempDirectory(root, stamp + "-");
        Path temp = folder.resolve("events.json.part");
        Path viewer = folder.resolve("viewer.html");
        try {
            try (JsonWriter out = new JsonWriter(Files.newBufferedWriter(temp, StandardOpenOption.CREATE_NEW))) {
                encode(out, snapshot, world);
            }
            try (InputStream html = GraphExport.class.getResourceAsStream("/causality-viewer.html")) {
                if (html == null) throw new FileNotFoundException("causality-viewer.html");
                Files.copy(html, viewer);
            }
            return Files.move(temp, folder.resolve("events.json"));
        } catch (IOException | RuntimeException failure) {
            // Only remove files in this attempt's fresh directory, never older exports.
            for (Path path : new Path[]{temp, viewer, folder}) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException cleanup) {
                    failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        }
    }

    private static void encode(JsonWriter out, CompoundTag data, String world) throws IOException {
        WorldCalendar calendar = Ledger.storedCalendar(data);
        long end = data.getLongOr("serial", 0);
        Journal journal = new Journal(data);
        CompoundTag objects = data.getCompoundOrEmpty("objects");
        Evidence evidence = new Evidence(data, end);
        out.beginObject()
                .name("format")
                .value("causality:graph/1")
                .name("world")
                .value(world)
                .name("profile")
                .value(data.getStringOr("profile", "-"))
                .name("version")
                .value(data.getStringOr("version", ""))
                .name("date")
                .value(calendar.at(data.getLongOr("clock", 0)).toString())
                .name("tick")
                .value(data.getLongOr("clock", 0))
                .name("names").beginObject();
        for (String id : new TreeSet<>(objects.keySet())) {
            CompoundTag generated = objects.getCompoundOrEmpty(id).getCompoundOrEmpty("generated");
            if (generated.contains("frozen")) strings(out, id, generated.getCompoundOrEmpty("frozen"));
        }
        out.endObject();
        dates(out, calendar, data.getLongOr("clock", 0), Long.MAX_VALUE, false);
        out.name("nodes").beginArray();
        for (long id = 1; id <= end; id++) {
            CompoundTag row = journal.read(id);
            if (row.isEmpty()) throw new IOException("Missing event " + id);
            out.beginObject()
                    .name("id")
                    .value(Long.toString(id))
                    .name("kind")
                    .value(row.contains("chapter") ? "chapter" : "event")
                    .name("tick")
                    .value(row.getLongOr("tick", 0));
            out.name("date").value(calendar.at(row.getLongOr("tick", 0), id).toString());
            dates(out, calendar, row.getLongOr("tick", 0), id, false);
            CompoundTag variants = row.getCompoundOrEmpty("variants");
            if (!variants.isEmpty()) {
                out.name("variants").beginObject();
                for (String code : new TreeSet<>(variants.keySet())) strings(out, code, variants.getCompoundOrEmpty(code));
                out.endObject();
            }
            fields(out, row, "chapter", "rule", "signal", "owner", "actor", "credit", "effects", "text", "title", "level", "continent", "domain", "continentName", "domainName", "theme", "zone");
            if (row.contains("objects")) {
                StringJoiner names = new StringJoiner(" · ");
                for (String key : row.getStringOr("objects", "").split(",")) {
                    names.add("@" + key + " " + objects.getCompoundOrEmpty(key).getStringOr("name", ""));
                    if (objects.contains(key)) evidence.attach(id, "objects", key, "participant");
                }
                out.name("participants").value(names.toString());
            }
            if (row.contains("views")) {
                out.name("views").beginObject();
                CompoundTag views = row.getCompoundOrEmpty("views");
                for (String key : new TreeSet<>(views.keySet()))
                    out.name(key).value(views.getStringOr(key, ""));
                out.endObject();
            }
            links(out, row, "trigger");
            out.name("provenance");
            JSON.toJson(evidence.events.getOrDefault(Long.toString(id), new JsonArray()), out);
            out.endObject();
        }
        CompoundTag jobs = data.getCompoundOrEmpty("jobs");
        int index = 0;
        for (String key : new TreeSet<>(jobs.keySet())) {
            CompoundTag row = jobs.getCompoundOrEmpty(key);
            out.beginObject()
                    .name("id")
                    .value("T" + (++index))
                    .name("kind")
                    .value("pending")
                    .name("tick")
                    .value(row.getLongOr("due", 0))
                    .name("timer")
                    .value(key);
            out.name("date").value(calendar.targetLabel(row.getLongOr("due", 0)));
            dates(out, calendar, row.getLongOr("due", 0), Long.MAX_VALUE, calendar.reform().isPresent());
            fields(out, row, "signal", "actor", "dimension", "continent", "domain", "continentName", "domainName", "theme", "zone");
            links(out, row, "timer");
            out.endObject();
        }
        out.endArray();
        out.name("provenance");
        JSON.toJson(evidence.records, out);
        out.name("causalLinks");
        JSON.toJson(evidence.edges, out);
        out.endObject();
    }

    /** Supplementary records and edges never manufacture journal nodes. Event IDs remain strings. */
    private static final class Evidence {
        final JsonObject records = new JsonObject();
        final JsonArray edges = new JsonArray();
        final Map<String, JsonArray> events = new HashMap<>();
        private final long end;

        Evidence(CompoundTag data, long end) {
            this.end = end;
            JsonArray timers = section("timers");
            int index = 0;
            for (Tag tag : data.getListOrEmpty("timerHistory")) {
                if (!(tag instanceof CompoundTag row)) continue;
                String id = "H" + (++index);
                JsonObject value = record(timers, row, id);
                references(value, row, "timers", id, "source", "previous");
                edge(row.getLongOr("previous", 0), row.getLongOr("source", 0), "timer",
                        row.getStringOr("action", ""), row.getStringOr("key", ""));
            }
            JsonArray failures = section("failures");
            for (Tag tag : data.getListOrEmpty("failedJobs")) {
                if (!(tag instanceof CompoundTag row)) continue;
                // The scheduler failure ID is not an event ID.
                String id = "F" + row.getLongOr("id", 0);
                JsonObject value = record(failures, row, id);
                value.addProperty("failureId", Long.toString(row.getLongOr("id", 0)));
                CompoundTag original = row.getCompoundOrEmpty("original");
                if (value.has("original")) value.getAsJsonObject("original").addProperty("parent", Long.toString(original.getLongOr("parent", 0)));
                attach(original.getLongOr("parent", 0), "failures", id, "parent");
            }
            JsonArray objects = section("objects");
            CompoundTag rows = data.getCompoundOrEmpty("objects");
            for (String id : new TreeSet<>(rows.keySet())) {
                CompoundTag row = rows.getCompoundOrEmpty(id);
                JsonObject value = record(objects, row, id);
                references(value, row, "objects", id, "origin", "version", "endEvent");
                edge(row.getLongOr("origin", 0), row.getLongOr("version", 0), "object", "update", id);
                edge(row.getLongOr("origin", 0), row.getLongOr("endEvent", 0), "object", "retire", id);
                // updated is a map of logical ticks, not journal sequence IDs.
                CompoundTag parent = rows.getCompoundOrEmpty(row.getStringOr("parent", ""));
                edge(parent.getLongOr("origin", 0), row.getLongOr("origin", 0), "object", "inherit", id);
            }
            JsonArray instances = section("instances");
            rows = data.getCompoundOrEmpty("editions");
            for (String id : new TreeSet<>(rows.keySet())) {
                CompoundTag row = rows.getCompoundOrEmpty(id);
                JsonObject value = record(instances, row, id);
                references(value, row, "instances", id, "source", "updated");
                edge(row.getLongOr("source", 0), row.getLongOr("updated", 0), "instance", "transition", id);
            }
            JsonArray relations = section("relations");
            index = 0;
            for (Tag tag : data.getListOrEmpty("links")) {
                if (!(tag instanceof CompoundTag row)) continue;
                String id = "R" + (++index);
                JsonObject value = record(relations, row, id);
                references(value, row, "relations", id, "openedBy", "closedBy");
                edge(row.getLongOr("openedBy", 0), row.getLongOr("closedBy", 0), "relation", "close", id);
            }
        }

        private JsonArray section(String type) {
            JsonArray result = new JsonArray();
            records.add(type, result);
            return result;
        }

        private static JsonObject record(JsonArray section, CompoundTag row, String id) {
            JsonObject result = NbtOps.INSTANCE.convertTo(JsonOps.INSTANCE, row).getAsJsonObject();
            result.addProperty("id", id);
            for (String flag : List.of("stale", "mutual", "claimed"))
                if (row.contains(flag)) result.addProperty(flag, row.getBooleanOr(flag, false));
            section.add(result);
            return result;
        }

        private void references(JsonObject value, CompoundTag row, String type, String id, String... names) {
            for (String name : names) if (row.contains(name)) {
                long source = row.getLongOr(name, 0);
                value.addProperty(name, Long.toString(source));
                attach(source, type, id, name);
            }
        }

        private void attach(long event, String type, String id, String role) {
            if (event <= 0 || event > end) return;
            JsonObject ref = new JsonObject();
            ref.addProperty("type", type);
            ref.addProperty("id", id);
            ref.addProperty("role", role);
            events.computeIfAbsent(Long.toString(event), ignored -> new JsonArray()).add(ref);
        }

        private void edge(long from, long to, String type, String action, String key) {
            // Zero denotes no event (e.g. fail/retry/discard), never a fabricated #0 node.
            if (from <= 0 || to <= from || to > end) return;
            JsonObject edge = new JsonObject();
            edge.addProperty("from", Long.toString(from));
            edge.addProperty("to", Long.toString(to));
            edge.addProperty("type", type);
            edge.addProperty("action", action);
            edge.addProperty("key", key);
            edges.add(edge);
        }
    }

    private static void strings(JsonWriter out, String key, CompoundTag values) throws IOException {
        out.name(key).beginObject();
        for (String id : new TreeSet<>(values.keySet())) out.name(id).value(values.getStringOr(id, ""));
        out.endObject();
    }

    private static void dates(JsonWriter out, WorldCalendar calendar, long tick, long serial, boolean approximate) throws IOException {
        var change = calendar.latest(tick, serial);
        if (change == null || calendar.at(tick, serial).era() != change.era()) return;
        out.name("dates").beginObject();
        for (String code : new TreeSet<>(change.generated().frozen().translations().keySet()))
            out.name(code).value((approximate ? "≈" : "") + calendar.label(tick, serial, code));
        out.endObject();
    }

    private static void fields(JsonWriter out, CompoundTag row, String... names) throws IOException {
        for (String name : names)
            if (row.contains(name))
                out.name(name).value(row.getStringOr(name, ""));
    }

    private static void links(JsonWriter out, CompoundTag row, String type) throws IOException {
        out.name("incoming").beginArray();
        long parent = row.getLongOr("parent", 0);
        if (parent > 0)
            out.beginObject()
                    .name("from")
                    .value(Long.toString(parent))
                    .name("type")
                    .value(type)
                    .endObject();
        CompoundTag reads = row.getCompoundOrEmpty("reads");
        for (String key : new TreeSet<>(reads.keySet()))
            out.beginObject()
                    .name("from")
                    .value(Long.toString(reads.getLongOr(key, 0)))
                    .name("type")
                    .value("fact")
                    .name("key")
                    .value(key)
                    .endObject();
        out.endArray();
    }
}
