package com.iafenvoy.causality.runtime.engine;

import com.iafenvoy.causality.data.event.EventInstance;
import com.iafenvoy.causality.data.event.condition.LinkedCondition;
import com.iafenvoy.causality.data.event.effect.InstanceEffect;
import com.iafenvoy.causality.data.event.effect.LinkEffect;
import com.iafenvoy.causality.data.world.Geography;
import com.iafenvoy.causality.data.world.Relation;
import net.minecraft.resources.Identifier;

import java.util.*;

/**
 * Copy only touched rows. Applying a rejected chain (including a preview) never reaches commit.
 */
final class WorldChanges {
    private final Turn turn;
    private ObjectStore store;
    private final Map<String, EventInstance> editions = new TreeMap<>();
    private final Map<String, EventInstance> latest = new TreeMap<>();
    private final Map<Integer, Relation> closed = new TreeMap<>();
    private final List<Relation> added = new ArrayList<>();

    WorldChanges(Turn turn) {
        this.turn = turn;
    }

    void bind(ObjectStore store) {
        this.store = store;
    }

    void commit() {
        this.store.editions.putAll(this.editions);
        this.editions.values().forEach(this.store::index);
        this.closed.forEach(this.store.links::set);
        int offset = this.store.links.size();
        this.store.links.addAll(this.added);
        for (int n = 0; n < this.added.size(); n++) this.store.index(offset + n, this.added.get(n));
    }

    EventInstance current(Identifier series) {
        return this.current(series, "", 0);
    }

    EventInstance current(Identifier series, String scope, long edition) {
        String lane = EventInstance.lane(series, scope);
        EventInstance old = edition == 0 ? this.latest.getOrDefault(lane, this.store.lanes.get(lane))
                : this.editions.getOrDefault(lane + "/" + edition, this.store.editions.get(lane + "/" + edition));
        if (old != null) this.turn.depends("instance/" + old.key(), old.updated());
        return old;
    }

    // A rule may join, set results and finish in a single journal entry.
    final Map<String, EventInstance> changes = new LinkedHashMap<>();
    private EventInstance due;

    void due(String path) {
        String key = path.substring("~instance/".length());
        this.due = this.store.editions.get(key);
        if (this.due == null) this.due = this.store.lanes.get(key);
        if (this.due == null || !this.due.active()) throw new IllegalStateException("Expired instance " + key);
    }

    void validateDeadline() {
        if (this.due == null) return;
        EventInstance updated = this.editions.get(this.due.key());
        if (updated == null || updated.active() && !updated.signal().isEmpty() && updated.due() <= this.turn.time)
            throw new IllegalStateException("Deadline did not advance " + this.due.key());
    }

    boolean matchesDue(Identifier series) {
        return this.due != null && this.due.series().equals(series);
    }

    String scope(String key) {
        Geography place = this.turn.origin.geography();
        if (key.startsWith("$input.")) {
            Object value = this.turn.request == null ? null : this.turn.request.facts().get(key.substring(7));
            if (!(value instanceof String scope) || scope.isBlank())
                throw new IllegalArgumentException("Expected nonempty string for " + key);
            return scope;
        }
        return switch (key) {
            case "$due" -> {
                if (this.due == null) throw new IllegalStateException("$due requires an instance deadline");
                yield this.due.scope();
            }
            case "$region", "$domain" -> {
                if (place == null) throw new IllegalStateException("Geography required for event key");
                yield place.continent() + "/" + place.domain();
            }
            case "$continent" -> {
                if (place == null) throw new IllegalStateException("Geography required for event key");
                yield place.continent();
            }
            default -> key;
        };
    }

    String participant(String ref) {
        if (ref.equals("actor")) {
            if (this.turn.request != null) return this.turn.request.actorId();
            if (this.turn.origin.actor() == null) throw new IllegalStateException("Actor required");
            return "player:" + this.turn.origin.actor();
        }
        if (ref.startsWith("player:")) return "player:" + UUID.fromString(ref.substring(7));
        return this.turn.objects.resolve(ref);
    }

    private void save(EventInstance row, String action) {
        this.latest.merge(row.lane(), row, (a, b) -> a.edition() > b.edition() ? a : b);
        this.editions.put(row.key(), row);
        this.changes.put(row.updated() + ":" + row.key(), row);
        String path = "~instance/" + (row.scope().isEmpty() ? row.series() : row.key());
        if (!Set.of("claim", "join", "result").contains(action))
            this.turn.timers.put(path, new Turn.Timer(path, row.due(), this.turn.serial(), row.active() && !row.signal().isEmpty() ? row.signal() : null));
        this.turn.note(action + " " + row.key() + " → " + row.stage());
    }

    private long deadline(String duration) {
        long ticks = this.turn.calendar.duration(this.turn.time, duration);
        if (ticks <= 0) throw new IllegalArgumentException("Expected positive delay");
        return Math.addExact(this.turn.time, ticks);
    }

    void transition(InstanceEffect op) {
        if (op.key().equals("$due") && !this.matchesDue(op.series()))
            throw new IllegalStateException("Wrong deadline series");
        String scope = this.scope(op.key());
        EventInstance old = this.current(op.series(), scope, op.edition());
        long serial = this.turn.serial();
        if (op.action().equals("open")) {
            if (old != null && old.active()) throw new IllegalStateException("Already active: " + old.key());
            String host = op.host().map(this.turn.objects::resolve).orElse("");
            this.save(new EventInstance(op.series(), old == null ? 1 : Math.incrementExact(old.edition()), host, op.stage(), op.delay().map(this::deadline).orElse(0L), op.onDue().map(Object::toString).orElse(""), serial, serial, false, scope, Map.of(), Set.of()), "open");
            return;
        }
        boolean claim = op.action().equals("claim");
        String participant = op.participant().map(this::participant).orElse(null);
        if (old == null || (claim ? !old.stage().equals("finished") || (participant == null ? old.claimed() || !old.claims().isEmpty() : old.claimedBy(participant)) : !old.active()))
            throw new IllegalStateException("Invalid " + op.action() + " for " + op.series());
        String stage = switch (op.action()) {
            case "cancel" -> "cancelled";
            case "finish" -> "finished";
            case "advance" -> op.stage();
            default -> old.stage();
        };
        String signal = op.onDue().map(Object::toString).orElse(old.signal());
        long due = op.delay().map(this::deadline).orElse(old.due());
        if (op.delay().isPresent() && signal.isEmpty()) throw new IllegalStateException("No deadline signal");
        if (!Set.of("join", "result", "claim").contains(op.action()) && due <= this.turn.time) signal = "";
        Map<String, String> results = new TreeMap<>(old.results());
        Set<String> claims = new TreeSet<>(old.claims());
        if (op.action().equals("join") && results.putIfAbsent(participant, "") != null)
            throw new IllegalStateException("Already participating");
        if (op.action().equals("result")) {
            if (!results.containsKey(participant)) throw new IllegalStateException("Not participating");
            results.put(participant, op.result().orElseThrow());
        }
        if (claim && participant != null) {
            if (!results.containsKey(participant) || results.get(participant).isEmpty())
                throw new IllegalStateException("No participant result");
            claims.add(participant);
        }
        this.save(new EventInstance(old.series(), old.edition(), old.host(), stage, due, signal, old.source(), serial, old.claimed() || claim && participant == null, old.scope(), results, claims), op.action());
    }

    private Relation get(int i) {
        return i < this.store.links.size() ? this.closed.getOrDefault(i, this.store.links.get(i)) : this.added.get(i - this.store.links.size());
    }

    private void close(int i, Relation r) {
        this.turn.depends("link/" + r.kind() + "/" + r.from() + "/" + r.to(), r.openedBy());
        Relation end = new Relation(r.kind(), r.from(), r.to(), r.mutual(), r.strength(), r.start(), this.turn.time, r.openedBy(), this.turn.serial());
        if (i < this.store.links.size()) this.closed.put(i, end);
        else this.added.set(i - this.store.links.size(), end);
    }

    private NavigableSet<Integer> candidates(Identifier kind, String a, String b, boolean reverse) {
        NavigableSet<Integer> result = new TreeSet<>(this.store.pairIndex.get(new ObjectStore.RelationKey(kind, a, b)));
        if (reverse)
            result.addAll(this.store.pairIndex.get(new ObjectStore.RelationKey(kind, b, a)));
        for (int n = 0; n < this.added.size(); n++) {
            Relation row = this.added.get(n);
            if (row.kind().equals(kind) && (row.connects(a, b) || reverse && row.connects(b, a)))
                result.add(this.store.links.size() + n);
        }
        return result;
    }

    boolean linked(LinkedCondition op) {
        String a = this.turn.objects.resolve(op.from()), b = this.turn.objects.resolve(op.to());
        for (int i : this.candidates(op.kind(), a, b, false).descendingSet()) {
            Relation r = this.get(i);
            if (r.kind().equals(op.kind()) && r.connects(a, b) && r.active(this.turn.time)) {
                this.turn.depends("link/" + r.kind() + "/" + a + "/" + b, r.openedBy());
                return r.strength() >= op.minimum();
            }
        }
        return false;
    }

    void link(LinkEffect op) {
        String a = this.turn.objects.resolve(op.from()), b = this.turn.objects.resolve(op.to());
        if (a.equals(b)) throw new IllegalArgumentException("Self link");
        for (int i : this.candidates(op.kind(), a, b, op.mutual()).descendingSet()) {
            Relation r = this.get(i);
            if (r.kind().equals(op.kind()) && r.active(this.turn.time) && (r.connects(a, b) || op.mutual() && r.connects(b, a)))
                this.close(i, r);
        }
        if (!op.remove()) this.added.add(new Relation(op.kind(), a, b, op.mutual(), op.strength(), this.turn.time,
                op.duration().map(this::deadline).orElse(Long.MAX_VALUE), this.turn.serial(), 0));
        this.turn.note((op.remove() ? "unlink " : "link ") + a + " " + op.kind() + " " + b);
    }

    void retired(String id) {
        TreeMap<String, EventInstance> hosts = new TreeMap<>(this.store.lanes);
        hosts.putAll(this.latest);
        for (EventInstance old : hosts.values())
            if (old.host().equals(id) && old.active()) {
                this.current(old.series(), old.scope(), old.edition());
                this.save(new EventInstance(old.series(), old.edition(), id, "cancelled", old.due(), "", old.source(), this.turn.serial(), old.claimed(), old.scope(), old.results(), old.claims()), "host retired");
            }
        Set<Integer> incident = new TreeSet<>(this.store.relationIndex.get(id));
        for (int n = 0; n < this.added.size(); n++) {
            Relation row = this.added.get(n);
            if (row.from().equals(id) || row.to().equals(id)) incident.add(this.store.links.size() + n);
        }
        for (int i : incident) {
            Relation r = this.get(i);
            if (r.active(this.turn.time) && (r.from().equals(id) || r.to().equals(id))) this.close(i, r);
        }
    }
}
