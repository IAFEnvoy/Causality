package com.iafenvoy.causality.runtime;

import com.iafenvoy.causality.Geography;
import com.iafenvoy.causality.HistoricalName;
import com.iafenvoy.causality.SectSite;
import com.iafenvoy.causality.WorldCalendar;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;

import java.util.*;

/**
 * The v1 layout is flat. Journal blocks and dynamic transaction keys share the root.
 */
record LedgerSnapshot(long clock, long seed, Scheduler scheduler, OfflineContinents continents, Optional<List<Point>> frame,
                      List<Reform> reforms,
                      Map<String, Site> sites, Map<String, Long> surveys, ObjectStore objects, CompoundTag records) {
    private static final Set<String> FIELDS = Set.of("clock", "seed", "jobs", "failedJobs", "lastFailure", "timerHistory", "continents", "frame", "eraChanges", "sectSites",
            "sectSurveys", "objects", "liveObjects", "nextObject", "objectVersions", "editions", "links", "regionalHistory", "milestones");
    private static final MapCodec<CompoundTag> RECORDS = MapCodec.assumeMapUnsafe(CompoundTag.CODEC).xmap(tag -> {
        CompoundTag rest = new CompoundTag();
        for (String key : tag.keySet())
            if (!FIELDS.contains(key)) rest.put(key, tag.get(key).copy());
        return rest;
    }, CompoundTag::copy);
    static final Codec<List<Reform>> REFORMS = indexed(Reform.CODEC);
    static final Codec<LedgerSnapshot> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.LONG.optionalFieldOf("clock", 0L).forGetter(LedgerSnapshot::clock),
            Codec.LONG.optionalFieldOf("seed", 0L).forGetter(LedgerSnapshot::seed),
            Scheduler.CODEC.forGetter(LedgerSnapshot::scheduler),
            OfflineContinents.CODEC.optionalFieldOf("continents").xmap(o -> o.orElseGet(() -> new OfflineContinents(Map.of())), c -> c.known().isEmpty() ? Optional.empty() : Optional.of(c)).forGetter(LedgerSnapshot::continents),
            indexed(Point.CODEC).optionalFieldOf("frame").forGetter(LedgerSnapshot::frame),
            REFORMS.optionalFieldOf("eraChanges", List.of()).forGetter(LedgerSnapshot::reforms),
            Codec.unboundedMap(Codec.STRING, Site.CODEC).optionalFieldOf("sectSites", Map.of()).forGetter(LedgerSnapshot::sites),
            Codec.unboundedMap(Codec.STRING, Codec.LONG).optionalFieldOf("sectSurveys", Map.of()).forGetter(LedgerSnapshot::surveys),
            ObjectStore.CODEC.forGetter(LedgerSnapshot::objects),
            RECORDS.forGetter(LedgerSnapshot::records)
    ).apply(i, LedgerSnapshot::new));

    // Older saves number entries with decimal string keys; map iteration is not chronological.
    private static <T> Codec<List<T>> indexed(Codec<T> codec) {
        return Codec.unboundedMap(Codec.STRING, codec).comapFlatMap(map -> {
            ArrayList<T> list = new ArrayList<>(map.size());
            for (int i = 0; i < map.size(); i++) {
                T value = map.get(Integer.toString(i));
                if (value == null)
                    return DataResult.error(() -> "Non-contiguous ledger sequence");
                list.add(value);
            }
            return DataResult.success(List.copyOf(list));
        }, list -> {
            LinkedHashMap<String, T> map = new LinkedHashMap<>();
            for (int i = 0; i < list.size(); i++)
                map.put(Integer.toString(i), list.get(i));
            return map;
        });
    }

    record Point(String dimension, int x, int z, Optional<Integer> bx, Optional<Integer> bz) {
        static final Codec<Point> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("dimension").forGetter(Point::dimension),
                Codec.INT.fieldOf("x").forGetter(Point::x),
                Codec.INT.fieldOf("z").forGetter(Point::z),
                Codec.INT.optionalFieldOf("bx").forGetter(Point::bx),
                Codec.INT.optionalFieldOf("bz").forGetter(Point::bz)
        ).apply(i, Point::new));

        static Point of(Ledger.Origin o) {
            return new Point(o.dimension(), o.x(), o.z(), Optional.of(o.blockX()), Optional.of(o.blockZ()));
        }

        Ledger.Origin origin() {
            return new Ledger.Origin(
                    null, "", this.dimension, this.x, this.z, null, this.bx.orElse(16 * this.x + 8), this.bz.orElse(16 * this.z + 8));
        }
    }

    record Reform(long tick, long source, String id, String name, HistoricalName generated) {
        static final Codec<Reform> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("tick").forGetter(Reform::tick),
                Codec.LONG.fieldOf("source").forGetter(Reform::source),
                Codec.STRING.fieldOf("id").forGetter(Reform::id),
                Codec.STRING.fieldOf("name").forGetter(Reform::name),
                HistoricalName.CODEC.fieldOf("generated").forGetter(Reform::generated)
        ).apply(i, Reform::new));

        static Reform of(WorldCalendar.Change c) {
            return new Reform(c.tick(), c.source(), c.era().id(), c.era().name(), c.generated());
        }

        WorldCalendar.Change resolve(WorldCalendar base) {
            return new WorldCalendar.Change(
                    this.tick, this.source, new WorldCalendar.Era(this.id, this.name, base.at(this.tick).year()), this.generated);
        }
    }

    record Site(long first, String name, String tier, boolean generated, String dimension, int x, int z,
                Geography place) {
        static final Codec<Site> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("first").forGetter(Site::first),
                Codec.STRING.fieldOf("name").forGetter(Site::name),
                Codec.STRING.fieldOf("tier").forGetter(Site::tier),
                Codec.BOOL.fieldOf("generated").forGetter(Site::generated),
                Codec.STRING.fieldOf("dimension").forGetter(Site::dimension),
                Codec.INT.fieldOf("x").forGetter(Site::x),
                Codec.INT.fieldOf("z").forGetter(Site::z),
                Geography.MAP_CODEC.forGetter(Site::place)
        ).apply(i, Site::new));

        static Site of(long first, SectSite s) {
            Ledger.Origin o = s.origin();
            return new Site(first, s.name(), s.tier(), s.generated(), o.dimension(), o.blockX(), o.blockZ(), o.geography());
        }

        SectSite resolve(String key) {
            return new SectSite(key, this.name, this.tier, this.generated,
                    new Ledger.Origin(null, "", this.dimension, this.x >> 4, this.z >> 4, this.place, this.x, this.z));
        }
    }

    record Scheduled(long due, long parent, String signal, Ledger.Origin origin) {
        private static final MapCodec<Ledger.Origin> ORIGIN = RecordCodecBuilder.mapCodec(i -> i.group(
                UUIDUtil.STRING_CODEC.optionalFieldOf("actor").forGetter(o -> Optional.ofNullable(o.actor())),
                Codec.STRING.optionalFieldOf("name", "").forGetter(Ledger.Origin::name),
                Codec.STRING.fieldOf("dimension").forGetter(Ledger.Origin::dimension),
                Codec.INT.fieldOf("x").forGetter(Ledger.Origin::x),
                Codec.INT.fieldOf("z").forGetter(Ledger.Origin::z),
                Geography.OPTIONAL.forGetter(o -> Optional.ofNullable(o.geography()))
        ).apply(i, (actor, name, dimension, x, z, place) -> new Ledger.Origin(actor.orElse(null),
                name, dimension, x, z).located(place.orElse(null))));
        static final Codec<Scheduled> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("due").forGetter(Scheduled::due),
                Codec.LONG.fieldOf("parent").forGetter(Scheduled::parent),
                Codec.STRING.fieldOf("signal").forGetter(Scheduled::signal),
                ORIGIN.forGetter(Scheduled::origin)
        ).apply(i, Scheduled::new));
    }
}
