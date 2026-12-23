package com.iafenvoy.causalitytest.probe;

import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.compat.sect.SectPublisher;
import com.iafenvoy.causality.data.world.SectSite;
import com.iafenvoy.causality.runtime.engine.Ledger;
import com.iafenvoy.causality.runtime.engine.Program;
import com.iafenvoy.mxt.sect.api.*;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

import java.util.*;
import java.util.stream.StreamSupport;

final class SiteChecks {
    static void verify(GameTestHelper test, Ledger ledger, Program plan) {
        MinecraftServer server = test.getLevel().getServer();
        ServerLevel level =
                StreamSupport.stream(server.getAllLevels().spliterator(), false)
                        .filter(SectApi::supports)
                        .findFirst()
                        .orElseThrow();
        List<SectSite.Holding> holdings = ledger.holdings(plan);
        SectSite.Holding ruin =
                holdings.stream()
                        .filter(h -> h.use() == SectSite.Use.RUIN)
                        .findFirst()
                        .orElseThrow();
        SectSiteId id = SectPublisher.id(level, ruin.site());
        try {
            SectPublisher.publish(level, holdings);
            SectSiteAppearance appearance = SectApi.siteAppearance(level, id);
            test.assertTrue(
                    SectApi.isAbandoned(level, id)
                            && appearance
                                    .appearanceProfile()
                                    .orElseThrow()
                                    .toString()
                                    .equals("sect:abandoned"),
                    "missing ruin profile");
            // Test-only: request the actual predicted start, not an artificial template.
            ChunkPos root = id.start().startChunk();
            ChunkAccess chunk =
                    level.getChunk(
                            root.x(),
                            root.z(),
                            ChunkStatus.STRUCTURE_STARTS,
                            true);
            StructurePieceSerializationContext context =
                    StructurePieceSerializationContext.fromLevel(level);
            StructureStart start =
                    chunk.getAllStarts().values().stream()
                            .filter(
                                    v ->
                                            v.isValid()
                                                    && v.createTag(context, root)
                                                            .contains("sect:ruin"))
                            .findFirst()
                            .orElseThrow(
                                    () -> new AssertionError("No physical ruin lock at " + root));
            CompoundTag locked = start.createTag(context, root);
            Ledger branch = new Ledger(ledger.snapshot());
            branch.fire(plan, Ledger.Origin.WORLD, "example:inherit", null);
            SectPublisher.publish(level, branch.holdings(plan));
            SectSite.Holding next =
                    branch.holdings(plan).stream()
                            .filter(
                                    h ->
                                            h.lastHolder().born() == 0
                                                    && h.use() == SectSite.Use.SUCCESSION)
                            .findFirst()
                            .orElseThrow();
            SectSiteId changed = SectPublisher.id(level, next.site());
            SectSiteAppearance occupied = SectApi.siteAppearance(level, changed);
            test.assertTrue(
                    occupied.state() == SectSiteState.OCCUPIED
                            && occupied.displayName()
                                    .orElseThrow()
                                    .localized("zh_cn")
                                    .equals(next.lastHolder().name()),
                    "owner name");
            SectPublisher.publish(level, List.of());
            test.assertTrue(
                    start.createTag(context, root).equals(locked),
                    "clearing logic rewrote a physical start");
            test.assertTrue(
                    SectApi.siteAppearance(level, id).state() == SectSiteState.DEFAULT,
                    "stale snapshot");
            SectPublisher.publish(level, new Ledger(ledger.snapshot()).holdings(plan));
            test.assertTrue(
                    SectApi.siteAppearance(level, id).equals(appearance)
                            && !SectApi.siteAppearance(level, changed).equals(occupied),
                    "snapshot restoration");
            Causality.LOGGER.info(
                    "Sect appearance verified: {} holdings, ruin {}, successor {}",
                    holdings.size(),
                    id,
                    next.lastHolder().name());
        } finally {
            SectPublisher.publish(level, List.of());
        }
    }
}
