package com.iafenvoy.causality.compat.sect;

import com.iafenvoy.causality.data.simulation.Simulation;
import com.iafenvoy.causality.data.world.Geography;
import com.iafenvoy.causality.data.world.SectSite;
import com.iafenvoy.causality.runtime.engine.Ledger;
import com.iafenvoy.causality.runtime.engine.ServerRuntime;
import com.iafenvoy.mxt.sect.api.*;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * The only class linking Sect. No chunk requests, no blocking waits, no generated-terrain
 * internals.
 */
public final class SectGeography {
    private static String key(ContinentId c) {
        return c.dimension().identifier() + "/" + c.layout() + "/" + c.x() + "/" + c.z();
    }

    public static boolean supports(ServerLevel level) {
        return SectApi.supports(level);
    }

    public static CompletableFuture<Optional<Geography>> at(ServerLevel level, int x, int z, String language) {
        MinecraftServer server = level.getServer();
        return SectApi.locationAtAsync(level, x, z).thenComposeAsync(result -> {
            if (result.isEmpty() || !SectApi.supports(level))
                return CompletableFuture.completedFuture(Optional.empty());
            LocationInfo loc = result.get();
            String cid = loc.continent().map(SectGeography::key).orElse("");
            String continent = loc.continent()
                    .flatMap(c -> SectApi.continentName(level, c))
                    .map(n -> n.localized(language))
                    .orElse("");
            String theme = loc.theme().map(DomainTheme::getSerializedName).orElse("");
            if (loc.domain().isEmpty())
                return CompletableFuture.completedFuture(Optional.of(new Geography(cid, "", continent, "", theme, loc.zone())));
            DomainId domain = loc.domain().get();
            return SectApi.domainName(level, domain)
                    .thenApply(name -> Optional.of(new Geography(cid, cid + "/" + domain.index(), continent, name.orElseThrow().localized(language), theme, loc.zone())));
        }, server);
    }

    // Only snapshot the origin plate of each supported dimension before history.
    // Sect completes its directory on the server executor, so startup must pump that queue.
    public static List<SectSite> initial(Simulation sim) {
        MinecraftServer server = ServerRuntime.server();
        List<SectSite> result = new LinkedList<>();
        for (ServerLevel level : server.getAllLevels())
            if (supports(level)) {
                CompletableFuture<List<SectSite>> future = survey(level, 0, 0, sim.language()).orTimeout(90, TimeUnit.SECONDS);
                server.managedBlock(future::isDone);
                result.addAll(future.getNow(List.of()));
            }
        return result;
    }

    public static CompletableFuture<List<SectSite>> survey(ServerLevel level, int x, int z, String language) {
        Optional<ContinentId> plate = SectApi.plateAt(level, x, z);
        return plate.map(continentId -> directory(level, continentId, language)).orElseGet(() -> CompletableFuture.completedFuture(List.of()));
    }

    public static CompletableFuture<List<SectSite>> surveyActive(ServerLevel level, Ledger.Origin point, String language) {
        return SectApi.locationAtAsync(level, point.blockX(), point.blockZ()).thenComposeAsync(loc -> loc.flatMap(LocationInfo::continent)
                .filter(id -> key(id).equals(point.geography().continent()))
                .map(id -> directory(level, id, language))
                .orElseGet(() -> CompletableFuture.completedFuture(List.of())), level.getServer());
    }

    private static CompletableFuture<List<SectSite>> directory(ServerLevel level, ContinentId continent, String language) {
        return SectApi.sects(level, continent).thenComposeAsync(list -> {
            ArrayList<SectSite> result = new ArrayList<>();
            CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
            for (SectInfo entry : list) {
                ChunkPos chunk = entry.id().startChunk();
                String id = key(entry.continent()) + "/" + entry.id().structure() + "/" + chunk.x() + "/" + chunk.z();
                int bx = entry.position().getX(), bz = entry.position().getZ();
                chain = chain.thenComposeAsync(ignored -> at(level, bx, bz, language)
                        .thenAccept(place -> result.add(new SectSite(id, entry.name().localized(language), entry.size().getSerializedName(), entry.status() == SectInfo.Status.GENERATED, new Ledger.Origin(null, "", entry.continent().dimension().identifier().toString(), bx >> 4, bz >> 4, place.orElseThrow(), bx, bz)))), level.getServer());
            }
            return chain.thenApply(done -> List.copyOf(result));
        }, level.getServer());
    }

    public static CompletableFuture<String> roster(ServerLevel level, int x, int z, String language) {
        return SectApi.locationAtAsync(level, x, z).thenComposeAsync(result -> {
            if (result.isEmpty() || result.get().domain().isEmpty() || !SectApi.supports(level))
                return CompletableFuture.completedFuture("—");
            return SectApi.sects(level, result.get().domain().get()).thenApply(list -> {
                StringJoiner names = new StringJoiner(" · ");
                for (SectInfo sect : list)
                    names.add(sect.name().localized(language) + " [" + sect.status() + "]");
                return list.size() + " : " + names;
            });
        }, level.getServer());
    }
}
