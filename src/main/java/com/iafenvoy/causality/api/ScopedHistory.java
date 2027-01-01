package com.iafenvoy.causality.api;

import com.iafenvoy.causality.Causality;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.SavedDataStorage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Predicate;

/**
 * World-local, append-only, scope-aware history. Only use on the server thread.
 */
public final class ScopedHistory extends SavedData {
    private static final int EVENT_SHARD_SIZE = 4096;
    private static final int REQUEST_BUCKETS = 256;

    private record Header(List<Entry> legacy, long archiveCount, List<Integer> buckets) {
        private static final Codec<Header> CODEC = RecordCodecBuilder.create(i -> i.group(
                Entry.CODEC.listOf().optionalFieldOf("entries", List.of()).forGetter(Header::legacy),
                Codec.LONG.optionalFieldOf("archive_count", 0L).forGetter(Header::archiveCount),
                Codec.INT.listOf().optionalFieldOf("bucket_sizes", List.of()).forGetter(Header::buckets)
        ).apply(i, Header::new));
    }

    private static final SavedDataType<ScopedHistory> TYPE = new SavedDataType<>(Identifier.fromNamespaceAndPath(Causality.MOD_ID, "scoped_history"), ScopedHistory::new, Header.CODEC.xmap(ScopedHistory::new, h -> new Header(h.legacy, h.archiveCount, Arrays.stream(h.bucketSizes).boxed().toList())), null);

    private static final Codec<EventShard> EVENT_CODEC = Entry.CODEC.listOf().fieldOf("entries").codec().xmap(EventShard::new, s -> s.entries);
    private static final Codec<RequestShard> REQUEST_CODEC = Codec.unboundedMap(Codec.STRING, Codec.LONG).fieldOf("positions").codec().xmap(RequestShard::new, s -> s.positions);

    private final List<Entry> legacy = new ArrayList<>();
    private final Map<String, Entry> legacyRequests = new HashMap<>();
    private long archiveCount;
    private final int[] bucketSizes = new int[REQUEST_BUCKETS];
    private boolean legacyIndex;
    private transient MinecraftServer server;
    private transient boolean recovered;
    // Only shards already complete on disk at world open are immutable. Dirty or
    // partially filled shards always stay with vanilla SavedDataStorage.
    private int sealedCount;
    private final Map<Integer, EventShard> sealed = new LinkedHashMap<>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, EventShard> eldest) {
            return this.size() > 4;
        }
    };

    private ScopedHistory() {
    }

    private ScopedHistory(Header header) {
        for (Entry entry : header.legacy()) {
            Entry old = this.legacyRequests.putIfAbsent(entry.request(), entry);
            if (old == null) this.legacy.add(entry);
            else if (!same(old, entry))
                throw new IllegalArgumentException("Conflicting legacy history request " + entry.request());
        }
        this.archiveCount = Math.max(0, header.archiveCount());
        this.legacyIndex = header.buckets().size() != REQUEST_BUCKETS
                || header.buckets().stream().anyMatch(n -> n < 0)
                || header.buckets().stream().mapToLong(Integer::longValue).sum() != this.archiveCount;
        if (!this.legacyIndex)
            for (int i = 0; i < REQUEST_BUCKETS; i++) this.bucketSizes[i] = header.buckets().get(i);
    }

    public static ScopedHistory of(MinecraftServer server) {
        if (!server.isSameThread()) throw new IllegalStateException("Off server thread");
        ScopedHistory history = server.getDataStorage().computeIfAbsent(TYPE);
        history.server = server;
        if (!history.recovered) history.recoverTail();
        return history;
    }

    private static boolean same(Entry a, Entry b) {
        return a.kind().equals(b.kind()) && a.facts().equals(b.facts()) && a.occurred() == b.occurred()
                && new HashSet<>(a.scopes()).containsAll(b.scopes()) && a.scopes().size() == b.scopes().size();
    }

    private static Identifier eventId(int index) {
        return Identifier.fromNamespaceAndPath(Causality.MOD_ID, "scoped_history/events/" + String.format(Locale.ROOT, "%08d", index));
    }

    private static Identifier requestId(int index) {
        return Identifier.fromNamespaceAndPath(Causality.MOD_ID, "scoped_history/requests/" + String.format(Locale.ROOT, "%04d", index));
    }

    private static int requestBucket(String request) {
        int h = request.hashCode();
        h ^= h >>> 16;
        return h & (REQUEST_BUCKETS - 1);
    }

    private static SavedDataType<EventShard> eventType(int index) {
        return new SavedDataType<>(eventId(index), EventShard::new, EVENT_CODEC, null);
    }

    private static SavedDataType<RequestShard> requestType(int index) {
        return new SavedDataType<>(requestId(index), RequestShard::new, REQUEST_CODEC, null);
    }

    private EventShard events(int index, boolean create) {
        SavedDataStorage storage = this.server.getDataStorage();
        if (index < this.sealedCount) {
            if (create) throw new IllegalStateException("Append into sealed history " + index);
            return this.sealed.computeIfAbsent(index, this::readSealed);
        }
        SavedDataType<EventShard> type = eventType(index);
        return create ? storage.computeIfAbsent(type) : storage.get(type);
    }

    private EventShard readSealed(int index) {
        Path path = eventId(index).withSuffix(".dat").resolveAgainst(
                this.server.getWorldPath(LevelResource.DATA));
        try {
            CompoundTag root = this.server.getDataStorage().readTagFromDisk(path, null, 0);
            ListTag rows = root.getCompoundOrEmpty("data").getListOrEmpty("entries");
            if (rows.size() != EVENT_SHARD_SIZE)
                throw new IllegalStateException("Incomplete sealed history shard " + path);
            // Decode only rows actually visited. Never publish NBT or mutable lists to callers.
            return new EventShard(rows);
        } catch (IOException failure) {
            throw new UncheckedIOException("Cannot read history " + path, failure);
        }
    }

    private RequestShard requests(int index, boolean create) {
        SavedDataStorage storage = this.server.getDataStorage();
        SavedDataType<RequestShard> type = requestType(index);
        return create ? storage.computeIfAbsent(type) : storage.get(type);
    }

    /**
     * Recover an append whose shard reached disk before the small header/request index.
     */
    private void recoverTail() {
        long count = this.archiveCount;
        this.sealedCount = Math.toIntExact(count / EVENT_SHARD_SIZE);
        Path data = this.server.getWorldPath(LevelResource.DATA);
        for (int i = 0; (long) i * EVENT_SHARD_SIZE < count; i++) {
            Path path = eventId(i).withSuffix(".dat").resolveAgainst(data);
            if (!Files.isRegularFile(path))
                throw new IllegalStateException("Missing durable history shard " + i + " at " + path);
        }
        if (count > 0) {
            long last = count - 1;
            EventShard tail = this.events(Math.toIntExact(last / EVENT_SHARD_SIZE), false);
            if (tail == null || tail.entries.size() <= last % EVENT_SHARD_SIZE)
                throw new IllegalStateException("History header ahead of durable events at " + last);
        }
        // A single save can cross multiple shards. Only walk beyond the durable header.
        while (true) {
            int index = Math.toIntExact(count / EVENT_SHARD_SIZE);
            int offset = (int) (count % EVENT_SHARD_SIZE);
            EventShard shard = this.events(index, false);
            if (shard == null) break;
            if (shard.entries.size() > EVENT_SHARD_SIZE || shard.entries.size() < offset)
                throw new IllegalStateException("Malformed history shard " + index);
            for (int row = offset; row < shard.entries.size(); row++) {
                Entry entry = shard.entries.get(row);
                if (this.legacyRequests.containsKey(entry.request()))
                    throw new IllegalStateException("Conflicting legacy request " + entry.request());
                RequestShard requests = this.requests(requestBucket(entry.request()), true);
                Long prior = requests.positions.putIfAbsent(entry.request(), count);
                if (prior != null && prior != count)
                    throw new IllegalStateException("Duplicate request during history recovery " + entry.request());
                if (prior == null) requests.setDirty();
                if (!this.legacyIndex) this.bucketSizes[requestBucket(entry.request())]++;
                count++;
            }
            if (shard.entries.size() < EVENT_SHARD_SIZE) break;
        }
        if (count != this.archiveCount) {
            this.archiveCount = count;
            this.setDirty();
        }
        if (this.legacyIndex) {
            // Before bucket manifests existed, verify the index cardinality once on migration.
            long total = 0;
            for (int i = 0; i < REQUEST_BUCKETS; i++) {
                RequestShard bucket = this.requests(i, false);
                this.bucketSizes[i] = bucket == null ? 0 : bucket.positions.size();
                total += this.bucketSizes[i];
            }
            if (total != this.archiveCount) this.rebuildRequests(-1);
            this.legacyIndex = false;
            this.setDirty();
        }
        this.recovered = true;
    }

    /**
     * Append cursor including non-public entries. Reads only the archive header.
     */
    public long highWater() {
        return (long) this.legacy.size() + this.archiveCount;
    }

    /**
     * All entries are retained for legacy callers. Prefer graphPage for large histories.
     */
    public List<Entry> graphEntries() {
        return this.collect(null, null, Long.MIN_VALUE, Long.MAX_VALUE, Long.MAX_VALUE, entry -> entry.facts().containsKey("graph.title"));
    }

    // Only on confirmed index damage. Stage replacements until all event rows validate.
    private void rebuildRequests(int only) {
        Int2ObjectMap<Object2LongMap<String>> replacements = new Int2ObjectOpenHashMap<>();
        for (int i = 0; i < REQUEST_BUCKETS; i++)
            if (only < 0 || only == i) replacements.put(i, new Object2LongOpenHashMap<>());
        for (long start = 0; start < this.archiveCount; start += EVENT_SHARD_SIZE) {
            EventShard shard = this.events(Math.toIntExact(start / EVENT_SHARD_SIZE), false);
            if (shard == null || shard.entries.size() != Math.min(EVENT_SHARD_SIZE, this.archiveCount - start))
                throw new IllegalStateException("Incomplete history at " + start);
            for (int row = 0; row < shard.entries.size(); row++) {
                String key = shard.entries.get(row).request();
                Map<String, Long> map = replacements.get(requestBucket(key));
                if (map != null && (this.legacyRequests.containsKey(key) || map.putIfAbsent(key, start + row) != null))
                    throw new IllegalStateException("Duplicate durable history request " + key);
            }
        }
        if (only >= 0 && replacements.get(only).size() != this.bucketSizes[only])
            throw new IllegalStateException("History manifest mismatch in bucket " + only);
        replacements.forEach((i, map) -> {
            RequestShard bucket = this.requests(i, true);
            bucket.positions.clear();
            bucket.positions.putAll(map);
            this.bucketSizes[i] = map.size();
            bucket.setDirty();
        });
        this.setDirty();
    }

    /**
     * Request-key lookup is routed to a small hash bucket and one event shard.
     */
    public Optional<Entry> find(String request) {
        Entry old = this.legacyRequests.get(request);
        if (old != null) return Optional.of(old);
        int bucket = requestBucket(request);
        RequestShard index = this.requests(bucket, false);
        if ((index == null ? 0 : index.positions.size()) != this.bucketSizes[bucket]) {
            this.rebuildRequests(bucket);
            index = this.requests(bucket, false);
        }
        if (index == null) return Optional.empty();
        Long position = index.positions.get(request);
        if (position == null) return Optional.empty();
        if (position < 0 || position >= this.archiveCount)
            throw new IllegalStateException("Invalid history index position " + position);
        EventShard shard = this.events((int) (position / EVENT_SHARD_SIZE), false);
        int row = (int) (position % EVENT_SHARD_SIZE);
        if (shard == null || row >= shard.entries.size())
            throw new IllegalStateException("Missing history event at " + position);
        Entry entry = shard.entries.get(row);
        if (!request.equals(entry.request()))
            throw new IllegalStateException("Inconsistent history request index at " + position);
        return Optional.of(entry);
    }

    public Entry record(List<Scope> scopes, String request, Identifier kind, long occurred, Map<String, String> facts) {
        Entry entry = new Entry(scopes, request, kind, occurred, CausalityTime.now(), facts);
        Optional<Entry> prior = this.find(request);
        if (prior.isPresent()) {
            if (!same(prior.get(), entry)) throw new IllegalArgumentException("Conflicting history request " + request);
            return prior.get();
        }
        int shardIndex = (int) (this.archiveCount / EVENT_SHARD_SIZE);
        EventShard shard = this.events(shardIndex, true);
        if (shard.entries.size() != this.archiveCount % EVENT_SHARD_SIZE)
            throw new IllegalStateException("History shard is not contiguous " + shardIndex);
        long position = this.archiveCount;
        shard.entries.add(entry);
        shard.setDirty();
        RequestShard requests = this.requests(requestBucket(request), true);
        Long previous = requests.positions.putIfAbsent(request, position);
        if (previous != null) throw new IllegalStateException("History request index collision " + request);
        requests.setDirty();
        this.bucketSizes[requestBucket(request)]++;
        this.archiveCount++;
        this.setDirty();
        return entry;
    }

    /**
     * Inclusive occurrence and knowledge bounds, returned in stable append order.
     */
    public List<Entry> query(Scope scope, long from, long through, long knownAt) {
        return this.collect(scope, null, from, through, knownAt, _ -> true);
    }

    /**
     * Bounded cursor query. Cursor offsets are stable while this append-only history grows.
     */
    public HistoryPage<Entry> queryPage(Scope scope, Identifier kind, String parent, long from, long through, long knownAt, long after, int limit) {
        return this.queryPage(scope, kind, parent, from, through, knownAt, after, limit, this.highWater());
    }

    /**
     * Pin the append boundary for filtered scans, including late arrivals with old occurrence dates.
     */
    public HistoryPage<Entry> queryPage(Scope scope, Identifier kind, String parent, long from, long through, long knownAt, long after, int limit, long water) {
        if (from > through) throw new IllegalArgumentException("Invalid occurrence bounds");
        return this.predicatePage(scope, from, through, knownAt, after, limit, water,
                entry -> (kind == null || entry.kind().equals(kind)) && (parent == null || parent.equals(entry.facts().get("graph.parent"))));
    }

    /**
     * Write at most one cursor page. Caller owns the writer and schedules subsequent pages.
     */
    public HistoryPage<Entry> exportPage(Writer out, long after, int limit) throws IOException {
        HistoryPage<Entry> page = this.queryPage(null, null, null, Long.MIN_VALUE, Long.MAX_VALUE, Long.MAX_VALUE, after, limit);
        if (page.gap()) throw new IOException("Missing archive segment at " + after);
        for (Entry e : page.entries()) {
            out.write(Entry.CODEC.encodeStart(JsonOps.INSTANCE, e).getOrThrow().toString());
            out.write(10);
        }
        return page;
    }

    public HistoryPage<Entry> graphPage(long after, int limit) {
        return this.predicatePage(null, Long.MIN_VALUE, Long.MAX_VALUE, Long.MAX_VALUE, after, limit, e -> e.facts().containsKey("graph.title"));
    }

    /**
     * Page within a previously captured append-only high-water mark.
     */
    public HistoryPage<Entry> graphPage(long after, int limit, long highWater) {
        long current = (long) this.legacy.size() + this.archiveCount;
        if (highWater < 0 || highWater > current) return new HistoryPage<>(List.of(), 0, current, true);
        return this.predicatePage(null, Long.MIN_VALUE, Long.MAX_VALUE, Long.MAX_VALUE, after, limit, highWater, e -> e.facts().containsKey("graph.title"));
    }

    /**
     * Bounded reverse scan. Use Long.MAX_VALUE as before to pin the current highWater.
     */
    public HistoryPage<Entry> recentPage(Scope scope, Identifier kind, String parent, long from, long through, long knownAt, long before, int limit) {
        if (from > through || limit < 1 || limit > 1024)
            throw new IllegalArgumentException("Invalid history page bounds");
        long highWater = (long) this.legacy.size() + this.archiveCount;
        if (before != Long.MAX_VALUE && (before < 0 || before > highWater))
            return new HistoryPage<>(List.of(), 0, highWater, true);
        long cursor = before == Long.MAX_VALUE ? highWater : before;
        ArrayList<Entry> rows = new ArrayList<>(limit);
        long scanned = 0;
        while (cursor > 0 && scanned < 4096 && rows.size() < limit) {
            long position = cursor - 1;
            Entry entry;
            if (position < this.legacy.size()) entry = this.legacy.get((int) position);
            else {
                long offset = position - this.legacy.size();
                EventShard shard = this.events((int) (offset / EVENT_SHARD_SIZE), false);
                int row = (int) (offset % EVENT_SHARD_SIZE);
                if (shard == null || row >= shard.entries.size())
                    return new HistoryPage<>(rows, 0, highWater, true);
                if (shard.outsideTime(row, from, through, knownAt)) {
                    cursor--;
                    scanned++;
                    continue;
                }
                entry = shard.entries.get(row);
            }
            cursor--;
            scanned++;
            if (entry.occurred() < from || entry.occurred() > through || entry.recorded() > knownAt) continue;
            if (scope != null && !entry.scopes().contains(scope)) continue;
            if (kind != null && !entry.kind().equals(kind)) continue;
            if (parent != null && !parent.equals(entry.facts().get("graph.parent"))) continue;
            rows.add(entry);
        }
        return new HistoryPage<>(rows, cursor, highWater, false);
    }

    public HistoryPage<Entry> causalPage(String parent, long after, int limit) {
        return this.predicatePage(null, Long.MIN_VALUE, Long.MAX_VALUE, Long.MAX_VALUE, after, limit, e -> parent.equals(e.facts().get("graph.parent")));
    }

    private HistoryPage<Entry> predicatePage(Scope scope, long from, long through, long knownAt, long after, int limit, Predicate<Entry> predicate) {
        return this.predicatePage(scope, from, through, knownAt, after, limit, (long) this.legacy.size() + this.archiveCount, predicate);
    }

    private HistoryPage<Entry> predicatePage(Scope scope, long from, long through, long knownAt, long after, int limit, long highWater, Predicate<Entry> predicate) {
        if (after < 0 || limit < 1 || limit > 1024) throw new IllegalArgumentException("Invalid history page bounds");
        long current = (long) this.legacy.size() + this.archiveCount;
        if (highWater < 0 || highWater > current) return new HistoryPage<>(List.of(), 0, current, true);
        if (after > highWater) return new HistoryPage<>(List.of(), 0, highWater, true);
        ArrayList<Entry> rows = new ArrayList<>(limit);
        long cursor = after, scanned = 0;
        while (cursor < highWater && scanned < 4096 && rows.size() < limit) {
            Entry entry;
            if (cursor < this.legacy.size()) entry = this.legacy.get((int) cursor);
            else {
                long offset = cursor - this.legacy.size();
                EventShard shard = this.events((int) (offset / EVENT_SHARD_SIZE), false);
                int row = (int) (offset % EVENT_SHARD_SIZE);
                if (shard == null || row >= shard.entries.size()) return new HistoryPage<>(rows, 0, highWater, true);
                if (shard.outsideTime(row, from, through, knownAt)) {
                    cursor++;
                    scanned++;
                    continue;
                }
                entry = shard.entries.get(row);
            }
            cursor++;
            scanned++;
            if ((scope == null || entry.scopes().contains(scope)) && entry.occurred() >= from && entry.occurred() <= through && entry.recorded() <= knownAt && predicate.test(entry))
                rows.add(entry);
        }
        return new HistoryPage<>(rows, cursor, highWater, false);
    }

    private List<Entry> collect(Scope scope, Identifier kind, long from, long through, long knownAt, Predicate<Entry> predicate) {
        ArrayList<Entry> result = new ArrayList<>();
        long cursor = 0;
        while (true) {
            HistoryPage<Entry> page = this.predicatePage(scope, from, through, knownAt, cursor, 1024, predicate);
            if (page.gap()) throw new IllegalStateException("Scoped history cursor gap at " + cursor);
            result.addAll(page.entries());
            if (page.nextCursor() >= page.highWater()) break;
            cursor = page.nextCursor();
        }
        if (kind != null) result.removeIf(e -> !e.kind().equals(kind));
        result.sort(Comparator.comparingLong(Entry::occurred).thenComparing(Entry::request));
        return List.copyOf(result);
    }

    public enum Level {GLOBAL, LOCAL, INDIVIDUAL}

    public record Scope(Level level, Identifier source, String id) {
        public static final Scope GLOBAL = new Scope(Level.GLOBAL, Identifier.fromNamespaceAndPath(Causality.MOD_ID, "world"), "*");

        public Scope {
            Objects.requireNonNull(level);
            Objects.requireNonNull(source);
            if (id.isBlank()) throw new IllegalArgumentException("Empty scope");
            if (level == Level.GLOBAL && (!source.toString().equals("causality:world") || !id.equals("*")))
                throw new IllegalArgumentException("Use Scope.GLOBAL");
        }

        static final Codec<Scope> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.xmap(Level::valueOf, Level::name).fieldOf("level").forGetter(Scope::level),
                Identifier.CODEC.fieldOf("source").forGetter(Scope::source),
                Codec.STRING.fieldOf("id").forGetter(Scope::id)
        ).apply(i, Scope::new));
    }

    public record Entry(List<Scope> scopes, String request, Identifier kind, long occurred, long recorded,
                        Map<String, String> facts) {
        public Entry {
            if (request.isBlank() || occurred > recorded) throw new IllegalArgumentException("Invalid history entry");
            scopes = scopes.stream().distinct().toList();
            if (scopes.isEmpty()) throw new IllegalArgumentException("No scopes");
            facts = Map.copyOf(facts);
        }

        public static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                Scope.CODEC.listOf().fieldOf("scopes").forGetter(Entry::scopes),
                Codec.STRING.fieldOf("request").forGetter(Entry::request),
                Identifier.CODEC.fieldOf("kind").forGetter(Entry::kind),
                Codec.LONG.fieldOf("occurred").forGetter(Entry::occurred),
                Codec.LONG.fieldOf("recorded").forGetter(Entry::recorded),
                Codec.unboundedMap(Codec.STRING, Codec.STRING).fieldOf("facts").forGetter(Entry::facts)
        ).apply(i, Entry::new));
    }

    private static final class EventShard extends SavedData {
        final List<Entry> entries;
        private ListTag diskRows;

        // A negative time test needs neither scope objects nor the potentially large facts map.
        // Fall back to the entry codec if the persisted shape changes.
        boolean outsideTime(int index, long from, long through, long knownAt) {
            if (this.diskRows == null || (from == Long.MIN_VALUE && through == Long.MAX_VALUE && knownAt == Long.MAX_VALUE))
                return false;
            if (!(this.diskRows.get(index) instanceof CompoundTag tag)) return false;
            if (!(tag.get("occurred") instanceof LongTag occurred)
                    || !(tag.get("recorded") instanceof LongTag recorded)) return false;
            return occurred.longValue() < from || occurred.longValue() > through || recorded.longValue() > knownAt;
        }

        EventShard() {
            this(new ArrayList<>());
        }

        EventShard(ListTag rows) {
            this.diskRows = rows;
            this.entries = new AbstractList<>() {
                private final Entry[] decoded = new Entry[rows.size()];

                @Override
                public int size() {
                    return this.decoded.length;
                }

                @Override
                public Entry get(int i) {
                    if (this.decoded[i] == null)
                        this.decoded[i] = Entry.CODEC.parse(NbtOps.INSTANCE, rows.get(i)).getOrThrow();
                    return this.decoded[i];
                }
            };
        }

        EventShard(List<Entry> entries) {
            this.entries = new ArrayList<>(entries);
        }
    }

    private static final class RequestShard extends SavedData {
        final Map<String, Long> positions;

        RequestShard() {
            this(new HashMap<>());
        }

        RequestShard(Map<String, Long> positions) {
            this.positions = new HashMap<>(positions);
        }
    }
}
