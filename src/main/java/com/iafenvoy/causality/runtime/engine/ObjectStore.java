package com.iafenvoy.causality.runtime.engine;

import com.google.common.collect.LinkedHashMultimap;
import com.google.common.collect.SetMultimap;
import com.google.common.collect.TreeMultimap;
import com.iafenvoy.causality.api.HistoryPage.Calibration;
import com.iafenvoy.causality.data.event.EventInstance;
import com.iafenvoy.causality.data.history.HistoricalName;
import com.iafenvoy.causality.data.world.Geography;
import com.iafenvoy.causality.data.world.RegionalHistory;
import com.iafenvoy.causality.data.world.Relation;
import com.iafenvoy.saturn.data.naming.NameAllocator;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;

import java.util.*;

/**
 * Only ObjectTurn edits a private copy of a row; committed rows are never mutated.
 */
final class ObjectStore {
    final Map<String, EventInstance> editions = new TreeMap<>();
    final Map<Identifier, EventInstance> latest = new TreeMap<>();
    final Map<String, EventInstance> lanes = new TreeMap<>();
    final SetMultimap<Identifier, String> seriesIndex = TreeMultimap.create();
    final SetMultimap<String, Integer> relationIndex = TreeMultimap.create();
    final SetMultimap<RelationKey, Integer> pairIndex = LinkedHashMultimap.create();
    final List<Relation> links = new ArrayList<>();
    final Map<String, RegionalHistory> regions = new TreeMap<>();
    final List<RegionalHistory.Milestone> milestones = new ArrayList<>();
    final HistoryIndex history = new HistoryIndex();
    long sequence;
    final Map<String, Row> rows = new HashMap<>();
    final Map<String, String> live = new HashMap<>();
    final Map<String, Long> versions = new HashMap<>();
    static final MapCodec<ObjectStore> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.LONG.optionalFieldOf("nextObject", 0L).forGetter(o -> o.sequence),
            Codec.unboundedMap(Codec.STRING, Row.CODEC).optionalFieldOf("objects", Map.of()).forGetter(o -> o.rows),
            Codec.unboundedMap(Codec.STRING, Codec.STRING).optionalFieldOf("liveObjects", Map.of()).forGetter(o -> o.live),
            Codec.unboundedMap(Codec.STRING, Codec.LONG).optionalFieldOf("objectVersions", Map.of()).forGetter(o -> o.versions),
            Codec.unboundedMap(Codec.STRING, EventInstance.CODEC).optionalFieldOf("editions", Map.of()).forGetter(o -> o.editions),
            Relation.CODEC.listOf().optionalFieldOf("links", List.of()).forGetter(o -> o.links),
            Codec.unboundedMap(Codec.STRING, RegionalHistory.CODEC).optionalFieldOf("regionalHistory", Map.of()).forGetter(o -> o.regions),
            RegionalHistory.Milestone.CODEC.listOf().optionalFieldOf("milestones", List.of()).forGetter(o -> o.milestones),
            HistoryIndex.Move.CODEC.listOf().optionalFieldOf("moves", List.of()).forGetter(o -> o.history.moves),
            HistoryIndex.CALIBRATION.listOf().optionalFieldOf("calibrations", List.of()).forGetter(o -> o.history.corrections)
    ).apply(i, ObjectStore::new));

    // Derived index: never serialized. A turn borrows it exclusively and only returns it on commit.
    NameAllocator available;

    NameAllocator borrowNames() {
        NameAllocator result = this.available;
        this.available = null;
        if (result == null) {
            result = NameAllocator.terms();
            for (Row row : this.rows.values()) if (row.generated != null) result.reserve(row.generated.selected());
        }
        return result;
    }

    void index(EventInstance row) {
        this.lanes.merge(row.lane(), row, (a, b) -> a.edition() > b.edition() ? a : b);
        this.latest.merge(row.series(), row, (a, b) -> a.source() > b.source() ? a : b);
        this.seriesIndex.put(row.series(), row.key());
    }

    void index(int id, Relation row) {
        this.relationIndex.put(row.from(), id);
        this.relationIndex.put(row.to(), id);
        this.pairIndex.put(new RelationKey(row.kind(), row.from(), row.to()), id);
        if (row.mutual())
            this.pairIndex.put(new RelationKey(row.kind(), row.to(), row.from()), id);
    }

    List<EventInstance> instances(Identifier series) {
        return this.seriesIndex.get(series).stream().map(this.editions::get).toList();
    }

    List<Relation> relationHistory(String id) {
        return this.relationIndex.get(id).stream().map(this.links::get).toList();
    }

    List<Relation> relations(String id, long tick) {
        return this.relationHistory(id).stream().filter(r -> r.active(tick)).toList();
    }

    ObjectStore() {
    }

    private ObjectStore(long sequence, Map<String, Row> rows, Map<String, String> live, Map<String, Long> versions, Map<String, EventInstance> editions, List<Relation> links, Map<String, RegionalHistory> regions, List<RegionalHistory.Milestone> milestones, List<HistoryIndex.Move> moves, List<Calibration> corrections) {
        corrections.forEach(this.history::correct);
        this.history.restore(rows, moves);
        this.regions.putAll(regions);
        this.milestones.addAll(milestones);
        this.editions.putAll(editions);
        for (EventInstance e : editions.values()) this.index(e);
        this.links.addAll(links);
        for (int n = 0; n < this.links.size(); n++) this.index(n, this.links.get(n));
        this.sequence = sequence;
        this.rows.putAll(rows);
        this.live.putAll(live);
        this.versions.putAll(versions);
    }

    record RelationKey(Identifier kind, String from, String to) {
    }

    static final class Row {
        HistoricalName generated;
        String type, name, region, parent = "", site = "";
        long born, origin, version;
        Long death, endEvent;
        Geography place;
        final Map<String, Integer> stats = new TreeMap<>();
        final Map<String, Long> updated = new TreeMap<>();
        final Map<String, String> relations = new TreeMap<>();
        static final Codec<Row> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("type").forGetter(o -> o.type),
                Codec.STRING.fieldOf("name").forGetter(o -> o.name),
                HistoricalName.CODEC.optionalFieldOf("generated").forGetter(o -> Optional.ofNullable(o.generated)),
                Codec.STRING.fieldOf("region").forGetter(o -> o.region),
                Codec.STRING.optionalFieldOf("parent", "").forGetter(o -> o.parent),
                Codec.STRING.optionalFieldOf("site", "").forGetter(o -> o.site),
                Codec.LONG.fieldOf("born").forGetter(o -> o.born),
                Codec.LONG.fieldOf("origin").forGetter(o -> o.origin),
                Codec.LONG.fieldOf("version").forGetter(o -> o.version),
                Codec.LONG.optionalFieldOf("death").forGetter(o -> Optional.ofNullable(o.death)),
                Codec.LONG.optionalFieldOf("endEvent").forGetter(o -> Optional.ofNullable(o.endEvent)),
                Geography.OPTIONAL.forGetter(o -> Optional.ofNullable(o.place)),
                Codec.unboundedMap(Codec.STRING, Codec.INT).fieldOf("stats").forGetter(o -> o.stats),
                Codec.unboundedMap(Codec.STRING, Codec.LONG).optionalFieldOf("updated", Map.of()).forGetter(o -> o.updated),
                Codec.unboundedMap(Codec.STRING, Codec.STRING).optionalFieldOf("relations", Map.of()).forGetter(o -> o.relations)
        ).apply(i, Row::new));

        Row() {
        }

        private Row(String type, String name, Optional<HistoricalName> generated, String region, String parent, String site, long born, long origin, long version, Optional<Long> death, Optional<Long> endEvent, Optional<Geography> place, Map<String, Integer> stats, Map<String, Long> updated, Map<String, String> relations) {
            this.type = type;
            this.name = name;
            this.generated = generated.orElse(null);
            this.region = region;
            this.parent = parent;
            this.site = site;
            this.born = born;
            this.origin = origin;
            this.version = version;
            this.death = death.orElse(null);
            this.endEvent = endEvent.orElse(null);
            this.place = place.orElse(null);
            this.stats.putAll(stats);
            this.updated.putAll(updated);
            this.relations.putAll(relations);
        }

        Row copy() {
            return new Row(this.type, this.name, Optional.ofNullable(this.generated), this.region, this.parent, this.site, this.born, this.origin, this.version,
                    Optional.ofNullable(this.death), Optional.ofNullable(this.endEvent), Optional.ofNullable(this.place), this.stats,
                    this.updated, this.relations);
        }
    }
}
