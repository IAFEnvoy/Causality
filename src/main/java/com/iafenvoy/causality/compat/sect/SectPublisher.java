package com.iafenvoy.causality.compat.sect;

import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.data.world.SectSite;
import com.iafenvoy.causality.data.world.WorldObject;
import com.iafenvoy.mxt.sect.api.*;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.saturn.data.naming.LocalizedName;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Isolated from older builds of Sect. Only the server thread publishes; no worldgen callbacks.
 */
public final class SectPublisher {
    private static final Identifier SOURCE = Causality.id("history");
    private static final Identifier RUIN = Identifier.parse("sect:abandoned");

    private SectPublisher() {
    }

    // Decode the v1 ledger key without assuming that dimension or structure paths lack slashes.
    public static SectSiteId id(ServerLevel level, SectSite site) {
        String prefix = level.dimension().identifier() + "/";
        if (!site.key().startsWith(prefix)) throw new IllegalArgumentException(site.key());
        String[] parts = site.key().substring(prefix.length()).split("/", 4);
        ContinentId continent = new ContinentId(Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[0]), level.dimension());
        String tail = parts[3];
        int z = tail.lastIndexOf('/'), x = tail.lastIndexOf('/', z - 1);
        ChunkPos chunk = new ChunkPos(Integer.parseInt(tail.substring(x + 1, z)), Integer.parseInt(tail.substring(z + 1)));
        return new SectSiteId(continent, new SectInfo.Id(Identifier.parse(tail.substring(0, x)), chunk));
    }

    public static void publish(ServerLevel level, List<SectSite.Holding> holdings) {
        if (!SectApi.supports(level)) return;
        Map<SectSiteId, SectSiteAppearance> snapshot = new HashMap<>();
        for (SectSite.Holding holding : holdings) {
            SectSite site = holding.site();
            if (!level.dimension().identifier().toString().equals(site.origin().dimension()))
                continue;
            SectSiteId key = id(level, site);
            boolean ruin = holding.use() == SectSite.Use.RUIN;
            WorldObject holder = holding.lastHolder();
            Optional<LocalizedName> name = holder.localizedName().filter(ignored -> !ruin && (!holder.parent().isEmpty() || !holder.name().equals(site.name())));
            long seed = level.getSeed();
            for (int i = 0; i < site.key().length(); i++)
                seed = (seed ^ site.key().charAt(i)) * 0x100000001b3L;
            snapshot.put(key, new SectSiteAppearance(ruin ? SectSiteState.ABANDONED : SectSiteState.OCCUPIED, name, ruin ? Optional.of(RUIN) : Optional.empty(), seed));
        }
        SectApi.publishSites(level, SOURCE, snapshot);
    }
}
