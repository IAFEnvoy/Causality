package com.iafenvoy.causality.runtime.engine;

import com.iafenvoy.causality.api.HistoryPage.Location;
import com.iafenvoy.causality.data.calendar.WorldCalendar;
import com.iafenvoy.causality.data.history.HistoricalName;
import com.iafenvoy.causality.data.world.Geography;
import com.iafenvoy.causality.data.world.SectSite;
import com.iafenvoy.causality.runtime.history.Journal;
import com.iafenvoy.causality.runtime.storage.FactStore;
import com.iafenvoy.causality.runtime.storage.PlayerStore;
import com.iafenvoy.causality.runtime.storage.TimelineProgress;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;

import java.util.List;
import java.util.Map;
import java.util.Optional;

record LedgerSnapshot(long clock, long seed, Scheduler scheduler, OfflineContinents continents,
                      Optional<List<Point>> frame, List<Reform> reforms, Map<String, Site> sites,
                      Map<String, Long> surveys, ObjectStore objects, Journal journal, FactStore facts,
                      PlayerStore players, TimelineProgress progress, Optional<Compatibility.Binding> binding,
                      Optional<WorldCalendar> calendar, Optional<SettlementLog> settlements) {
    static final Codec<List<Reform>> REFORMS = Reform.CODEC.listOf();
    static final Codec<LedgerSnapshot> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.LONG.optionalFieldOf("clock", 0L).forGetter(LedgerSnapshot::clock),
            Codec.LONG.optionalFieldOf("seed", 0L).forGetter(LedgerSnapshot::seed),
            Scheduler.CODEC.forGetter(LedgerSnapshot::scheduler),
            OfflineContinents.CODEC.optionalFieldOf("continents").xmap(o -> o.orElseGet(() -> new OfflineContinents(Map.of())), c -> c.known().isEmpty() ? Optional.empty() : Optional.of(c)).forGetter(LedgerSnapshot::continents),
            Point.CODEC.listOf().optionalFieldOf("frame").forGetter(LedgerSnapshot::frame),
            REFORMS.optionalFieldOf("eraChanges", List.of()).forGetter(LedgerSnapshot::reforms),
            Codec.unboundedMap(Codec.STRING, Site.CODEC).optionalFieldOf("sectSites", Map.of()).forGetter(LedgerSnapshot::sites),
            Codec.unboundedMap(Codec.STRING, Codec.LONG).optionalFieldOf("sectSurveys", Map.of()).forGetter(LedgerSnapshot::surveys),
            ObjectStore.CODEC.forGetter(LedgerSnapshot::objects),
            Journal.CODEC.fieldOf("journal").forGetter(LedgerSnapshot::journal),
            FactStore.CODEC.fieldOf("facts").forGetter(LedgerSnapshot::facts),
            PlayerStore.CODEC.fieldOf("players").forGetter(LedgerSnapshot::players),
            TimelineProgress.CODEC.fieldOf("progress").forGetter(LedgerSnapshot::progress),
            Compatibility.Binding.CODEC.optionalFieldOf("binding").forGetter(LedgerSnapshot::binding),
            WorldCalendar.BASE_CODEC.optionalFieldOf("calendar").forGetter(LedgerSnapshot::calendar),
            SettlementLog.CODEC.optionalFieldOf("settlements").forGetter(LedgerSnapshot::settlements)
    ).apply(i, LedgerSnapshot::new));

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
            return new Ledger.Origin(null, "", this.dimension, this.x, this.z, null, this.bx.orElse(16 * this.x + 8), this.bz.orElse(16 * this.z + 8));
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
            return new WorldCalendar.Change(this.tick, this.source, new WorldCalendar.Era(this.id, this.name, base.at(this.tick).year()), this.generated);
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

        Location location() {
            return new Location(this.dimension, this.x, this.z, this.place);
        }

        SectSite resolve(String key) {
            return new SectSite(key, this.name, this.tier, this.generated, new Ledger.Origin(null, "", this.dimension, this.x >> 4, this.z >> 4, this.place, this.x, this.z));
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
        ).apply(i, (actor, name, dimension, x, z, place) -> new Ledger.Origin(actor.orElse(null), name, dimension, x, z).located(place.orElse(null))));
        static final Codec<Scheduled> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("due").forGetter(Scheduled::due),
                Codec.LONG.fieldOf("parent").forGetter(Scheduled::parent),
                Codec.STRING.fieldOf("signal").forGetter(Scheduled::signal),
                ORIGIN.forGetter(Scheduled::origin)
        ).apply(i, Scheduled::new));
    }
}
