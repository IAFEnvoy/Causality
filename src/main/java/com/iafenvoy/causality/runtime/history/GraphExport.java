package com.iafenvoy.causality.runtime.history;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.stream.JsonWriter;
import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.api.HistoryPage;
import com.iafenvoy.causality.api.ScopedHistory;
import com.iafenvoy.causality.data.calendar.WorldCalendar;
import com.iafenvoy.causality.data.world.Geography;
import com.iafenvoy.causality.runtime.engine.Ledger;
import com.iafenvoy.causality.runtime.engine.ServerRuntime;
import com.mojang.serialization.JsonOps;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import java.io.BufferedWriter;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;

/**
 * Capture once on the game thread. Only the private ledger copy and immutable pages are visited by the writer.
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
        ScopedHistory history = ScopedHistory.of(server);
        long highWater = history.highWater();
        boolean paged = highWater > 8192;
        List<ScopedHistory.Entry> scoped = paged ? List.of() : history.graphEntries();
        Path root = server.getServerDirectory().resolve("causality-exports");
        String world = server.getWorldData().getLevelName();
        if (this.writer == null)
            this.writer = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("causality-export").factory());
        source.sendSuccess(() -> Component.translatable(PREFIX + "started"), false);
        this.running = this.writer.submit(() -> {
            try {
                Path path = write(snapshot, world, root, scoped).toAbsolutePath().normalize();
                Path archive = paged ? writeHistoryPages(server, root, highWater) : null;
                Causality.LOGGER.info("Event graph: {}{}", path, archive == null ? "" : " and " + archive);
                String output = archive == null ? path.toString() : path + " · " + archive;
                server.execute(() -> source.sendSuccess(() -> Component.translatable(PREFIX + "done", output), false));
            } catch (Exception ex) {
                Causality.LOGGER.error("Graph export failed", ex);
                server.execute(() -> source.sendFailure(Component.translatable(PREFIX + "failed")));
            }
        });
        return 1;
    }

    private static Path writeHistoryPages(MinecraftServer server, Path root, long highWater) throws Exception {
        Files.createDirectories(root);
        String stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(LocalDateTime.now());
        Path temp = Files.createTempFile(root, ".history-", ".part");
        try {
            try (BufferedWriter out = Files.newBufferedWriter(temp)) {
                long cursor = 0;
                while (cursor < highWater) {
                    long after = cursor;
                    CompletableFuture<HistoryPage<ScopedHistory.Entry>> future = new CompletableFuture<>();
                    server.execute(() -> {
                        if (future.isCancelled()) return;
                        try {
                            future.complete(ScopedHistory.of(server).graphPage(after, 512, highWater));
                        } catch (RuntimeException failure) {
                            future.completeExceptionally(failure);
                        }
                    });
                    HistoryPage<ScopedHistory.Entry> page = future.get(30, TimeUnit.SECONDS);
                    if (page.gap()) throw new IOException("History archive gap at " + after);
                    for (ScopedHistory.Entry entry : page.entries()) {
                        out.write(ScopedHistory.Entry.CODEC.encodeStart(JsonOps.INSTANCE, entry).getOrThrow().toString());
                        out.write('\n');
                    }
                    if (page.nextCursor() <= cursor)
                        throw new IOException("History export did not advance at " + cursor);
                    cursor = page.nextCursor();
                }
            }
            Path target = root.resolve("history-" + stamp + ".ndjson");
            for (int i = 0; Files.exists(target); i++)
                target = root.resolve("history-" + stamp + "-" + (i + 1) + ".ndjson");
            return Files.move(temp, target);
        } catch (Exception failure) {
            cleanup(temp, failure);
            throw failure;
        }
    }

    @Override
    public void close() {
        // The exporter may be waiting for a server-thread page during shutdown.
        if (this.running != null) this.running.cancel(true);
        if (this.writer != null) this.writer.close();
        this.writer = null;
        this.running = null;
    }

    public static Path write(CompoundTag snapshot, String world, Path root) throws IOException {
        return write(snapshot, world, root, List.of());
    }

    public static Path write(CompoundTag snapshot, String world, Path root, List<ScopedHistory.Entry> scoped) throws IOException {
        Files.createDirectories(root);
        String stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(LocalDateTime.now());
        Path temp = Files.createTempFile(root, ".events-", ".part");
        try {
            try (JsonWriter out = new JsonWriter(Files.newBufferedWriter(temp))) {
                encode(out, snapshot, world, scoped);
            }
            ensureViewer(root);
            String base = "events-" + stamp;
            for (int index = 0; ; index++) {
                Path target = root.resolve(base + (index == 0 ? "" : "-" + index) + ".json");
                try {
                    return Files.move(temp, target);
                } catch (FileAlreadyExistsException duplicate) {
                    // Another export completed during the same second.
                }
            }
        } catch (IOException | RuntimeException failure) {
            cleanup(temp, failure);
            throw failure;
        }
    }

    private static void ensureViewer(Path root) throws IOException {
        Path viewer = root.resolve("viewer.html");
        byte[] content;
        try (InputStream html = GraphExport.class.getResourceAsStream("/causality-viewer.html")) {
            if (html == null) throw new FileNotFoundException("causality-viewer.html");
            content = html.readAllBytes();
        }
        if (Files.isRegularFile(viewer) && Files.size(viewer) == content.length && Arrays.equals(Files.readAllBytes(viewer), content))
            return;
        Path temp = Files.createTempFile(root, ".viewer-", ".part");
        try {
            Files.write(temp, content);
            Files.move(temp, viewer, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException failure) {
            cleanup(temp, failure);
            throw failure;
        }
    }

    private static void cleanup(Path temp, Exception failure) {
        try {
            Files.deleteIfExists(temp);
        } catch (IOException cleanup) {
            failure.addSuppressed(cleanup);
        }
    }

    private static void encode(JsonWriter out, CompoundTag data, String world, List<ScopedHistory.Entry> scoped) throws IOException {
        WorldCalendar calendar = Ledger.storedCalendar(data);
        Journal journal = Journal.CODEC.parse(NbtOps.INSTANCE, data.getCompoundOrEmpty("journal")).getOrThrow(message -> new IOException("Missing event or invalid journal: " + message));
        long end = journal.size();
        CompoundTag binding = data.getCompoundOrEmpty("binding");
        CompoundTag objects = data.getCompoundOrEmpty("objects");
        Evidence evidence = new Evidence(data, end);
        out.beginObject()
                .name("format").value("causality:graph/1")
                .name("world").value(world)
                .name("profile").value(binding.getStringOr("profile", "-"))
                .name("version").value(binding.getStringOr("version", ""))
                .name("date").value(calendar.at(data.getLongOr("clock", 0)).toString())
                .name("tick").value(data.getLongOr("clock", 0))
                .name("names").beginObject();
        for (String id : new TreeSet<>(objects.keySet())) {
            CompoundTag generated = objects.getCompoundOrEmpty(id).getCompoundOrEmpty("generated");
            if (generated.contains("frozen")) strings(out, id, generated.getCompoundOrEmpty("frozen"));
        }
        out.endObject();
        dates(out, calendar, data.getLongOr("clock", 0), Long.MAX_VALUE, false);
        out.name("nodes").beginArray();
        for (long id = 1; id <= end; id++) {
            JournalRecord row = journal.read(id);
            out.beginObject().name("id").value(Long.toString(id))
                    .name("kind").value(row instanceof JournalRecord.Chapter ? "chapter" : "event")
                    .name("tick").value(row.tick())
                    .name("date").value(calendar.at(row.tick(), id).toString());
            dates(out, calendar, row.tick(), id, false);
            switch (row) {
                case JournalRecord.Chapter chapter -> {
                    out.name("chapter").value(chapter.chapter()).name("text").value(chapter.text());
                    strings(out, "views", chapter.views());
                    links(out, 0, Map.of(), "trigger");
                }
                case JournalEntry event -> {
                    out.name("rule").value(event.rule()).name("signal").value(event.signal()).name("owner").value(event.owner()).name("effects").value(event.effects());
                    if (event.actor().isPresent()) out.name("actor").value(event.actor().get().toString());
                    if (event.credit().isPresent()) out.name("credit").value(event.credit().get());
                    if (event.title().isPresent()) out.name("title").value(event.title().get());
                    if (event.level().isPresent()) out.name("level").value(event.level().get());
                    if (event.geography().isPresent()) {
                        Geography place = event.geography().get();
                        out.name("continent").value(place.continent()).name("domain").value(place.domain())
                                .name("continentName").value(place.continentName()).name("domainName").value(place.domainName())
                                .name("theme").value(place.theme()).name("zone").value(place.zone());
                    }
                    if (!event.variants().isEmpty()) {
                        out.name("variants").beginObject();
                        for (String code : new TreeSet<>(event.variants().keySet()))
                            strings(out, code, event.variants().get(code));
                        out.endObject();
                    }
                    if (event.objects().isPresent()) {
                        StringJoiner names = new StringJoiner(" · ");
                        for (String key : event.objects().get().split(",")) {
                            names.add("@" + key + " " + objects.getCompoundOrEmpty(key).getStringOr("name", ""));
                            if (objects.contains(key)) evidence.attach(id, "objects", key, "participant");
                        }
                        out.name("participants").value(names.toString());
                    }
                    if (event.views().isPresent()) strings(out, "views", event.views().get());
                    links(out, event.parent(), event.reads(), "trigger");
                }
            }
            out.name("provenance");
            JSON.toJson(evidence.events.getOrDefault(Long.toString(id), new JsonArray()), out);
            out.endObject();
        }
        // A separate ID space keeps journal serials and cursors intact.
        Map<String, String> ids = new HashMap<>();
        for (ScopedHistory.Entry row : scoped) {
            Map<String, String> fields = row.facts();
            String id = "S" + (ids.size() + 1);
            out.beginObject().name("id").value(id).name("kind").value("event")
                    .name("rule").value(row.kind().toString()).name("signal").value(row.kind().toString())
                    .name("tick").value(row.occurred()).name("recorded").value(row.recorded())
                    .name("date").value(calendar.at(row.occurred()).toString())
                    .name("title").value(fields.get("graph.title"));
            for (String field : List.of("effects", "owner", "participants", "continent", "domain", "continentName", "domainName"))
                if (fields.containsKey("graph." + field)) out.name(field).value(fields.get("graph." + field));
            out.name("incoming").beginArray();
            String parent = ids.get(fields.get("graph.parent"));
            if (parent != null) {
                out.beginObject().name("from").value(parent).name("type").value("trigger").endObject();
                JsonObject edge = new JsonObject();
                edge.addProperty("from", parent);
                edge.addProperty("to", id);
                edge.addProperty("type", "trigger");
                edge.addProperty("action", "scoped");
                edge.addProperty("key", row.kind().toString());
                evidence.edges.add(edge);
            }
            out.endArray().name("provenance").beginArray().endArray().endObject();
            ids.put(row.request(), id);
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
            links(out, row.getLongOr("parent", 0), Map.of(), "timer");
            out.endObject();
        }
        out.endArray();
        out.name("provenance");
        JSON.toJson(evidence.records, out);
        out.name("causalLinks");
        JSON.toJson(evidence.edges, out);
        out.endObject();
    }

    /**
     * Supplementary records and edges never manufacture journal nodes. Event IDs remain strings.
     */
    private static final class Evidence {
        final JsonObject records = new JsonObject();
        final JsonArray edges = new JsonArray();
        final Map<String, JsonArray> events = new HashMap<>();
        private final long end;

        Evidence(CompoundTag data, long end) {
            this.end = end;
            JsonArray timers = this.section("timers");
            int index = 0;
            for (Tag tag : data.getListOrEmpty("timerHistory")) {
                if (!(tag instanceof CompoundTag row)) continue;
                String id = "H" + (++index);
                JsonObject value = record(timers, row, id);
                this.references(value, row, "timers", id, "source", "previous");
                this.edge(row.getLongOr("previous", 0), row.getLongOr("source", 0), "timer", row.getStringOr("action", ""), row.getStringOr("key", ""));
            }
            JsonArray failures = this.section("failures");
            for (Tag tag : data.getListOrEmpty("failedJobs")) {
                if (!(tag instanceof CompoundTag row)) continue;
                // The scheduler failure ID is not an event ID.
                String id = "F" + row.getLongOr("id", 0);
                JsonObject value = record(failures, row, id);
                value.addProperty("failureId", Long.toString(row.getLongOr("id", 0)));
                CompoundTag original = row.getCompoundOrEmpty("original");
                if (value.has("original"))
                    value.getAsJsonObject("original").addProperty("parent", Long.toString(original.getLongOr("parent", 0)));
                this.attach(original.getLongOr("parent", 0), "failures", id, "parent");
            }
            JsonArray objects = this.section("objects");
            CompoundTag rows = data.getCompoundOrEmpty("objects");
            for (String id : new TreeSet<>(rows.keySet())) {
                CompoundTag row = rows.getCompoundOrEmpty(id);
                JsonObject value = record(objects, row, id);
                this.references(value, row, "objects", id, "origin", "version", "endEvent");
                this.edge(row.getLongOr("origin", 0), row.getLongOr("version", 0), "object", "update", id);
                this.edge(row.getLongOr("origin", 0), row.getLongOr("endEvent", 0), "object", "retire", id);
                // updated is a map of logical ticks, not journal sequence IDs.
                CompoundTag parent = rows.getCompoundOrEmpty(row.getStringOr("parent", ""));
                this.edge(parent.getLongOr("origin", 0), row.getLongOr("origin", 0), "object", "inherit", id);
            }
            JsonArray instances = this.section("instances");
            rows = data.getCompoundOrEmpty("editions");
            for (String id : new TreeSet<>(rows.keySet())) {
                CompoundTag row = rows.getCompoundOrEmpty(id);
                JsonObject value = record(instances, row, id);
                this.references(value, row, "instances", id, "source", "updated");
                this.edge(row.getLongOr("source", 0), row.getLongOr("updated", 0), "instance", "transition", id);
            }
            JsonArray relations = this.section("relations");
            index = 0;
            for (Tag tag : data.getListOrEmpty("links")) {
                if (!(tag instanceof CompoundTag row)) continue;
                String id = "R" + (++index);
                JsonObject value = record(relations, row, id);
                this.references(value, row, "relations", id, "openedBy", "closedBy");
                this.edge(row.getLongOr("openedBy", 0), row.getLongOr("closedBy", 0), "relation", "close", id);
            }
        }

        private JsonArray section(String type) {
            JsonArray result = new JsonArray();
            this.records.add(type, result);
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
            for (String name : names)
                if (row.contains(name)) {
                    long source = row.getLongOr(name, 0);
                    value.addProperty(name, Long.toString(source));
                    this.attach(source, type, id, name);
                }
        }

        private void attach(long event, String type, String id, String role) {
            if (event <= 0 || event > this.end) return;
            JsonObject ref = new JsonObject();
            ref.addProperty("type", type);
            ref.addProperty("id", id);
            ref.addProperty("role", role);
            this.events.computeIfAbsent(Long.toString(event), ignored -> new JsonArray()).add(ref);
        }

        private void edge(long from, long to, String type, String action, String key) {
            // Zero denotes no event (e.g. fail/retry/discard), never a fabricated #0 node.
            if (from <= 0 || to <= from || to > this.end) return;
            JsonObject edge = new JsonObject();
            edge.addProperty("from", Long.toString(from));
            edge.addProperty("to", Long.toString(to));
            edge.addProperty("type", type);
            edge.addProperty("action", action);
            edge.addProperty("key", key);
            this.edges.add(edge);
        }
    }

    private static void strings(JsonWriter out, String key, CompoundTag values) throws IOException {
        out.name(key).beginObject();
        for (String id : new TreeSet<>(values.keySet())) out.name(id).value(values.getStringOr(id, ""));
        out.endObject();
    }

    private static void dates(JsonWriter out, WorldCalendar calendar, long tick, long serial, boolean approximate) throws IOException {
        WorldCalendar.Change change = calendar.latest(tick, serial);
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

    private static void strings(JsonWriter out, String key, Map<String, String> values) throws IOException {
        out.name(key).beginObject();
        for (String id : new TreeSet<>(values.keySet())) out.name(id).value(values.get(id));
        out.endObject();
    }

    private static void links(JsonWriter out, long parent, Map<String, Long> reads, String type) throws IOException {
        out.name("incoming").beginArray();
        if (parent > 0)
            out.beginObject()
                    .name("from").value(Long.toString(parent))
                    .name("type").value(type)
                    .endObject();
        for (String key : new TreeSet<>(reads.keySet()))
            out.beginObject()
                    .name("from").value(Long.toString(reads.get(key)))
                    .name("type").value("fact")
                    .name("key").value(key)
                    .endObject();
        out.endArray();
    }
}
