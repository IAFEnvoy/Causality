package com.iafenvoy.causality.api;

import com.iafenvoy.causality.Causality;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.*;

/**
 * World-local history shared by multiple scopes. Only use on the server thread. Never retain across world loads.
 */
public final class ScopedHistory extends SavedData {
    private static final SavedDataType<ScopedHistory> TYPE = new SavedDataType<>(Identifier.fromNamespaceAndPath(Causality.MOD_ID, "scoped_history"), ScopedHistory::new, Entry.CODEC.listOf().xmap(ScopedHistory::new, h -> h.entries).fieldOf("entries").codec(), null);
    private final List<Entry> entries = new ArrayList<>();
    private final Map<String, Entry> requests = new HashMap<>();
    private final Map<Scope, List<Entry>> index = new HashMap<>();

    private ScopedHistory() {
    }

    private ScopedHistory(List<Entry> saved) {
        for (Entry entry : saved) this.insert(entry);
    }

    public static ScopedHistory of(MinecraftServer server) {
        if (!server.isSameThread()) throw new IllegalStateException("Off server thread");
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    private Entry insert(Entry entry) {
        Entry old = this.requests.putIfAbsent(entry.request(), entry);
        if (old == null) {
            this.entries.add(entry);
            for (Scope scope : entry.scopes()) this.index.computeIfAbsent(scope, k -> new ArrayList<>()).add(entry);
        } else if (!old.kind().equals(entry.kind()) || !old.facts().equals(entry.facts())
                || old.occurred() != entry.occurred() || !old.scopes().containsAll(entry.scopes())
                || old.scopes().size() != entry.scopes().size())
            throw new IllegalArgumentException("Conflicting history request " + entry.request());
        return old == null ? entry : old;
    }

    /**
     * Only explicitly published descriptions are visible in the administrative graph.
     */
    public List<Entry> graphEntries() {
        return this.entries.stream().filter(e -> e.facts().containsKey("graph.title"))
                .sorted(Comparator.comparingLong(Entry::occurred).thenComparing(Entry::request)).toList();
    }

    public Optional<Entry> find(String request) {
        return Optional.ofNullable(this.requests.get(request));
    }

    public Entry record(List<Scope> scopes, String request, Identifier kind, long occurred, Map<String, String> facts) {
        Entry entry = new Entry(scopes, request, kind, occurred, CausalityTime.now(), facts);
        Entry result = this.insert(entry);
        if (result == entry) this.setDirty();
        return result;
    }

    /**
     * Inclusive occurrence range and knowledge cutoff. Stable order for equal ticks.
     */
    public List<Entry> query(Scope scope, long from, long through, long knownAt) {
        return this.index.getOrDefault(scope, List.of()).stream()
                .filter(e -> e.occurred() >= from && e.occurred() <= through && e.recorded() <= knownAt)
                .sorted(Comparator.comparingLong(Entry::occurred)).toList();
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
}
