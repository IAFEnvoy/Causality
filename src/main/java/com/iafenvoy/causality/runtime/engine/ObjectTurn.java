package com.iafenvoy.causality.runtime.engine;

import com.iafenvoy.causality.data.event.effect.EventNameEffect;
import com.iafenvoy.causality.data.history.HistoricalName;
import com.iafenvoy.causality.data.world.Geography;
import com.iafenvoy.causality.data.world.SectSite;
import com.iafenvoy.causality.runtime.engine.ObjectStore.Row;
import com.iafenvoy.causality.util.SeededDraw;
import com.iafenvoy.saturn.data.naming.CompiledNamePool;
import com.iafenvoy.saturn.data.naming.LocalizedName;
import com.iafenvoy.saturn.data.naming.NameAllocator;
import com.iafenvoy.saturn.data.naming.Naming;

import java.util.*;

/**
 * Copy-on-write transaction over logical objects. Dead objects remain addressable but never enter a
 * draw.
 */
final class ObjectTurn {
    private final Turn turn;
    private ObjectStore store;
    private final Map<String, Row> writes = new TreeMap<>();
    private NameAllocator allocator;
    private long sequence;
    private String self, target, created, title;
    private final Set<String> participants = new LinkedHashSet<>();
    private final List<String> summary = new ArrayList<>();
    private final Map<String, Long> membership = new TreeMap<>();
    String addressed;

    void finish(String level) {
        if (!this.participants.isEmpty())
            this.turn.participants.put(this.turn.serial(), String.join(",", this.participants));
        if (level.equals("summary") && !this.summary.isEmpty())
            this.turn.summaries.put(this.turn.serial(), String.join("; ", this.summary));
    }

    ObjectTurn(Turn turn) {
        this.turn = turn;
    }

    void bind(ObjectStore store) {
        this.store = store;
        this.turn.world.bind(store);
        this.sequence = store.sequence;
    }

    void commit() {
        this.turn.world.commit();
        if (this.writes.isEmpty()) return;
        this.store.history.commit(this.store.rows, this.writes, this.turn.time);
        this.writes.forEach((id, row) -> {
            this.store.rows.put(id, row);
            if (row.death != null) this.store.live.remove(id);
            else this.store.live.put(id, row.type);
        });
        this.store.versions.putAll(this.membership);
        this.store.sequence = this.sequence;
        if (this.allocator != null) this.store.available = this.allocator;
    }

    private Row row(String id) {
        return this.writes.containsKey(id) ? this.writes.get(id) : this.store.rows.get(id);
    }

    String resolve(String ref) {
        String id = switch (ref) {
            case "self" -> this.self;
            case "target" -> this.target;
            case "created" -> this.created;
            default -> ref;
        };
        Row row = id == null ? null : this.row(id);
        if (row == null || row.death != null) throw new IllegalStateException("Missing live object: " + ref);
        this.participants.add(id);
        this.turn.depends("object/" + id, row.version);
        return id;
    }

    void relocate(String id, SectSite site) {
        Row old = this.store.rows.get(id);
        this.turn.depends("object/" + id, old.version);
        this.turn.depends("vacancy/" + site.key(), this.store.history.latest.get(site.key()).eventId());
        this.participants.add(id);
        Row row = this.edit(id);
        row.site = site.key();
        row.place = site.origin().geography();
        row.region = row.place.domain().isEmpty() ? row.place.continentName() : row.place.domainName();
        this.membership.put(row.type, this.turn.serial());
    }

    private Row edit(String id) {
        Row r = this.writes.computeIfAbsent(id, k -> {
            Row original = this.store.rows.get(k);
            return original == null ? new Row() : original.copy();
        });
        if (r.death != null) throw new IllegalStateException("Object is retired: " + id);
        r.version = this.turn.serial();
        return r;
    }

    private List<String> active(String type) {
        Set<String> ids = new TreeSet<>();
        for (String id : this.store.live.keySet()) if (this.store.live.get(id).equals(type)) ids.add(id);
        this.writes.forEach((id, r) -> {
            if (r.death != null) ids.remove(id);
            else if (type.equals(r.type)) ids.add(id);
        });
        return new ArrayList<>(ids);
    }

    List<String> select(Program.Rule rule) {
        this.self = this.target = this.created = this.title = null;
        if (!rule.scope().contains(":")) return List.of("");
        List<String> ids = this.active(rule.scope());
        if (rule.selector() != null) {
            if (this.addressed != null) ids.removeIf(id -> !id.equals(this.addressed));
            List<String> result = List.copyOf(rule.selector().select(List.copyOf(ids), Naming.key(this.turn.seed, rule.id() + "/" + this.turn.time + "/" + this.turn.serial())));
            Set<String> allowed = new HashSet<>(ids);
            for (String id : result)
                if (!allowed.remove(id)) throw new IllegalArgumentException("Invalid or duplicate selection: " + id);
            return result;
        }
        if (this.addressed != null) {
            if (!ids.remove(this.addressed)) return List.of();
            if (rule.selection().equals("pair")) {
                if (ids.isEmpty()) return List.of();
                this.target = ids.get(SeededDraw.draw(this.turn.seed,
                        "target/" + this.addressed + "/" + rule.id() + "/" + this.turn.time, ids.size()));
            }
            return List.of(this.addressed);
        }
        if (rule.selection().equals("all")) return ids;
        boolean pair = rule.selection().equals("pair");
        if (ids.size() < (pair ? 2 : 1)) return List.of();
        String key = "objects/v1/" + rule.id() + "/" + this.turn.time + "/" + this.turn.serial();
        String first = ids.remove(SeededDraw.draw(this.turn.seed, key, ids.size()));
        if (pair) this.target = ids.get(SeededDraw.draw(this.turn.seed, key + "/target", ids.size()));
        return List.of(first);
    }

    void begin(String id) {
        this.created = this.title = null;
        this.participants.clear();
        this.summary.clear();
        if (id.isEmpty()) return;
        this.self = id;
        if (this.addressed == null || this.target != null) this.membershipRead(this.row(id).type);
        for (String key : this.target == null ? List.of(this.self) : List.of(this.self, this.target)) {
            this.participants.add(key);
            Row r = this.row(key);
            this.turn.depends("object/" + key, r.version);
            this.turn.note(key + "=" + r.name);
        }
    }

    private void membershipRead(String type) {
        this.turn.depends("population/" + type, this.membership.getOrDefault(type, this.store.versions.getOrDefault(type, 0L)));
    }

    boolean capacity(ObjectCatalog.Type type) {
        this.membershipRead(type.id());
        return this.active(type.id()).size() < type.limit();
    }

    void spawn(ObjectCatalog.Type type) {
        this.spawn(type, null);
    }

    void spawn(ObjectCatalog.Type type, SectSite site) {
        if (!this.capacity(type)) {
            this.created = null;
            this.turn.note("population cap");
            return;
        }
        String id = Long.toString(++this.sequence);
        String key = "objects/v1/" + type.id() + "/" + id;
        Row r = this.edit(id);
        r.type = type.id();
        if (site != null) r.name = site.name();
        else {
            // Never leak reservations from rejected chains into the committed ledger.
            if (this.allocator == null) this.allocator = this.store.borrowNames();
            ObjectCatalog catalog = this.turn.plan.catalog();
            Naming.Name selected = this.allocator.allocate(type.names(), Naming.key(this.turn.seed, key));
            r.generated = new HistoricalName(selected, catalog.naming().render(selected));
            r.name = r.generated.frozen().localized(catalog.language());
        }
        if (site != null) r.site = site.key();
        Geography place = this.turn.origin.geography();
        if (place == null && this.self != null && type.id().equals(this.turn.plan.simulation().sectType()))
            place = this.row(this.self).place;
        if (place != null && !place.continent().isEmpty()) {
            r.place = place;
            r.region = place.domain().isEmpty() ? place.continentName() : place.domainName();
        } else
            r.region = type.regions().get(SeededDraw.draw(this.turn.seed, key + "/region", type.regions().size()));
        r.born = this.turn.time;
        r.origin = this.turn.serial();
        if (this.self != null) r.parent = this.self;
        r.stats.putAll(type.facts());
        this.membership.put(type.id(), this.turn.serial());
        type.growth().keySet().forEach(k -> this.forecast(id, r, type, k));
        this.participants.add(id);
        this.created = id;
        this.turn.note("spawn #" + id + " " + r.name);
    }

    // Closed form for an independent linear stat. Reads never mutate it or reset fractional
    // periods.
    static int value(Row r, ObjectCatalog.Type type, String key, long tick) {
        int base = r.stats.getOrDefault(key, 0);
        ObjectCatalog.Growth g = type.growth().get(key);
        if (g == null) return base;
        long born = r.born, last = r.updated.getOrDefault(key, born);
        long end = r.death == null ? tick : r.death;
        long steps = g.interval().index(born, end) - g.interval().index(born, last);
        return Math.toIntExact(Math.addExact(base, Math.multiplyExact(steps, g.amount())));
    }

    int stat(String key) {
        if (this.self == null) throw new IllegalStateException("stat requires object scope");
        Row r = this.row(this.self);
        int n = value(r, this.turn.plan.catalog().type(r.type), key, this.turn.time);
        this.turn.note(key + "=" + n);
        return n;
    }

    void write(String key, int amount, String op) {
        String id = op.equals("target_add") ? this.target : this.self;
        Row r = this.edit(id);
        ObjectCatalog.Type type = this.turn.plan.catalog().type(r.type);
        int old = value(r, type, key, this.turn.time);
        int n = op.equals("stat_set") ? amount : Math.addExact(old, amount);
        ObjectCatalog.Growth g = type.growth().get(key);
        if (g != null) {
            long born = r.born, last = r.updated.getOrDefault(key, born);
            long steps = g.interval().index(born, this.turn.time) - g.interval().index(born, last);
            if (steps > 0)
                this.summary.add(this.name(id) + "." + key + " ×" + steps + ": " + r.stats.getOrDefault(key, 0) + " → " + old);
        }
        this.summary.add(this.name(id) + "." + key + ": " + old + " → " + n);
        r.stats.put(key, n);
        r.updated.put(key, this.turn.time);
        this.forecast(id, r, type, key);
        this.turn.note(id + "." + key + "=" + n);
    }

    // Only a crossing in the direction of constant growth is scheduled. Writes replace the
    // forecast.
    private void forecast(String id, Row r, ObjectCatalog.Type type, String key) {
        ObjectCatalog.Growth g = type.growth().get(key);
        if (g == null || g.threshold() == null) return;
        String path = "object:" + id + "|~threshold/" + key;
        if (r.death != null) {
            this.turn.timers.put(path, new Turn.Timer(path, 0, this.turn.serial(), null));
            return;
        }
        long delta = (long) g.threshold() - value(r, type, key, this.turn.time);
        if (delta == 0 || (delta > 0) != (g.amount() > 0)) {
            this.turn.timers.put(path, new Turn.Timer(path, 0, this.turn.serial(), null));
            return;
        }
        long steps = Math.ceilDiv(delta, (long) g.amount());
        long index = Math.addExact(g.interval().index(r.born, this.turn.time), steps);
        long due = g.interval().at(r.born, index);
        this.turn.timers.put(path, new Turn.Timer(path, due, this.turn.serial(), g.signal()));
    }

    String relation() {
        if (this.target == null) throw new IllegalStateException("relation requires pair");
        return this.row(this.self).relations.getOrDefault(this.target, "none");
    }

    void relate(String kind) {
        for (String id : List.of(this.self, this.target)) {
            Row r = this.edit(id);
            Map<String, String> links = r.relations;
            String other = id.equals(this.self) ? this.target : this.self;
            if (kind.equals("none")) links.remove(other);
            else links.put(other, kind);
        }
        this.turn.note(this.self + " ↔ " + this.target + " " + kind);
    }

    void retire(boolean other) {
        String id = other ? this.target : this.self;
        Row r = this.edit(id);
        this.turn.world.retired(id);
        r.death = this.turn.time;
        r.endEvent = this.turn.serial();
        ObjectCatalog.Type type = this.turn.plan.catalog().type(r.type);
        this.membership.put(type.id(), this.turn.serial());
        type.growth().keySet().forEach(k -> this.forecast(id, r, type, k));
        this.turn.note("retire #" + id);
    }

    // A successor is a new identity. Only the physical address is inherited.
    void succeed(ObjectCatalog.Type type) {
        Row old = this.row(this.self);
        this.retire(false);
        this.spawn(type);
        Row next = this.edit(Objects.requireNonNull(this.created));
        next.site = old.site;
        next.place = old.place;
        next.region = old.region;
    }

    String created() {
        return this.created;
    }

    private String name(String id) {
        return id == null ? "" : this.row(id).name;
    }

    private String name(String id, String language) {
        if (id == null) return "";
        Row row = this.row(id);
        return row.generated == null ? row.name : row.generated.frozen().localized(language);
    }

    String format(String text, String language) {
        Geography place = this.turn.origin.geography();
        if (place == null && this.self != null) place = this.row(this.self).place;
        if (place != null) text = place.format(text);
        return text.replace("{self}", this.name(this.self, language)).replace("{target}", this.name(this.target, language))
                .replace("{created}", this.name(this.created, language)).replace("{region}", this.self == null ? "" : this.row(this.self).region)
                .replace("{event}", this.title == null ? "" : this.turn.variant(this.turn.serial(), language).getOrDefault("title", this.title));
    }

    void title(CompiledNamePool pool, EventNameEffect.Title definition) {
        String id = definition.pool().toString();
        String key = "event/v1/" + id + "/" + this.turn.time + "/" + this.turn.serial();
        ObjectCatalog catalog = this.turn.plan.catalog();
        LocalizedName stem = catalog.naming().render(pool.draw(Naming.key(this.turn.seed, key)));
        LocalizedName pattern = definition.patterns().get(SeededDraw.draw(this.turn.seed, key + "/pattern", definition.patterns().size()));
        this.turn.date();
        Set<String> languages = this.turn.languages();
        languages.addAll(pattern.translations().keySet());
        for (String language : languages) {
            String text = this.format(pattern.localized(language), language).replace("{stem}", stem.localized(language))
                    .replace("{era}", this.turn.calendar.eraLabel(this.turn.time, this.turn.serial(), language));
            this.turn.variant(this.turn.serial(), language).put("title", text);
        }
        this.title = this.turn.variant(this.turn.serial(), catalog.language()).get("title");
        this.turn.titles.put(this.turn.serial(), this.title);
        this.turn.note("title=" + this.title);
    }
}
