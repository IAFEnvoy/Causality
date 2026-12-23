package com.iafenvoy.causalitytest.probe;

import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.SectSite;
import com.iafenvoy.causality.compat.sect.SectPublisher;
import com.iafenvoy.causality.runtime.Ledger;
import com.iafenvoy.causality.runtime.Program;
import com.iafenvoy.mxt.sect.api.*;

import net.minecraft.gametest.framework.GameTestHelper;

import java.util.*;

final class SiteChecks {
    static void verify(GameTestHelper test, Ledger ledger, Program plan) {
        var server = test.getLevel().getServer();
        var level =
                java.util.stream.StreamSupport.stream(server.getAllLevels().spliterator(), false)
                        .filter(SectApi::supports)
                        .findFirst()
                        .orElseThrow();
        var holdings = ledger.holdings(plan);
        var ruin =
                holdings.stream()
                        .filter(h -> h.use() == SectSite.Use.RUIN)
                        .findFirst()
                        .orElseThrow();
        var id = SectPublisher.id(level, ruin.site());
        try {
            SectPublisher.publish(level, holdings);
            var appearance = SectApi.siteAppearance(level, id);
            test.assertTrue(
                    SectApi.isAbandoned(level, id)
                            && appearance
                                    .appearanceProfile()
                                    .orElseThrow()
                                    .toString()
                                    .equals("sect:abandoned"),
                    "missing ruin profile");
            // Test-only: request the actual predicted start, not an artificial template.
            var root = id.start().startChunk();
            var chunk =
                    level.getChunk(
                            root.x(),
                            root.z(),
                            net.minecraft.world.level.chunk.status.ChunkStatus.STRUCTURE_STARTS,
                            true);
            var context =
                    net.minecraft.world.level.levelgen.structure.pieces
                            .StructurePieceSerializationContext.fromLevel(level);
            var start =
                    chunk.getAllStarts().values().stream()
                            .filter(
                                    v ->
                                            v.isValid()
                                                    && v.createTag(context, root)
                                                            .contains("sect:ruin"))
                            .findFirst()
                            .orElseThrow(
                                    () -> new AssertionError("No physical ruin lock at " + root));
            var locked = start.createTag(context, root);
            var branch = new Ledger(ledger.snapshot());
            branch.fire(plan, Ledger.Origin.WORLD, "example:inherit", null);
            SectPublisher.publish(level, branch.holdings(plan));
            var next =
                    branch.holdings(plan).stream()
                            .filter(
                                    h ->
                                            h.lastHolder().born() == 0
                                                    && h.use() == SectSite.Use.SUCCESSION)
                            .findFirst()
                            .orElseThrow();
            var changed = SectPublisher.id(level, next.site());
            var occupied = SectApi.siteAppearance(level, changed);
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
