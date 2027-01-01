package com.iafenvoy.causalitytest.probe;

import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.api.CausalityEvents;
import com.iafenvoy.causality.api.HistoryPage;
import com.iafenvoy.causality.api.SectResidences;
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
    private static void verifyMigration(GameTestHelper test, Ledger ledger, Program plan, List<SectSite.Holding> holdings,
                                        SectResidences.Residence vacant, long tick) {
        Ledger branch = new Ledger(ledger.snapshot());
        SectSite.Holding live = holdings.stream().filter(h -> h.lastHolder().alive()).findFirst().orElseThrow();
        String sect = live.lastHolder().id();
        SectResidences.Residence source = branch.residences(tick).orElseThrow().forSect(sect).orElseThrow();
        Ledger geo = new Ledger(ledger.snapshot());
        SectSite original = live.site();
        Ledger.Origin o = original.origin();
        SectSite calibrated = new SectSite(original.key(), original.name(), original.tier(), true,
                new Ledger.Origin(null, "", o.dimension(), o.x(), o.z(), o.geography(), o.blockX() + 4, o.blockZ()));
        long revision = geo.geographyRevision();
        geo.survey(plan, List.of(calibrated, calibrated));
        geo = new Ledger(geo.snapshot());
        HistoryPage.Calibration fix = geo.geographyChanges(revision, 1).entries().getFirst();
        SectResidences.Residence corrected = geo.residences(tick).orElseThrow().forSect(sect).orElseThrow();
        test.assertTrue(geo.geographyRevision() == revision + 1 && fix.before().blockX() == o.blockX()
                && corrected.blockX() == o.blockX() + 4 && corrected.version() == source.version()
                && ledger.geographyChanges(revision + 1, 1).gap(), "geography correction");
        long before = branch.residenceChanges(Long.MIN_VALUE, tick, 0, 1).highWater();
        HistoryPage<HistoryPage.Life> lives = branch.objectChanges(0, 1);
        test.assertTrue(lives.nextCursor() == 1 && lives.highWater() > 1
                && branch.objectChanges(lives.highWater() + 1, 1).gap(), "life cursor");
        CausalityEvents.Response receipt = branch.relocate(plan, sect, vacant.key(), source.version(), vacant.version());
        test.assertTrue(receipt.receipt().isPresent(), "move " + receipt);
        test.assertTrue(branch.relocate(plan, sect, vacant.key(), source.version(), vacant.version()).receipt().isEmpty(),
                "duplicate move");
        Ledger saved = new Ledger(branch.snapshot());
        HistoryPage<HistoryPage.Address> first = saved.residenceChanges(tick, tick, before, 1);
        HistoryPage<HistoryPage.Address> second = saved.residenceChanges(tick, tick, first.nextCursor(), 1);
        HistoryPage.Address out = first.entries().getFirst();
        HistoryPage.Address in = second.entries().getFirst();
        test.assertTrue(!out.arrived() && in.arrived() && out.eventId() == in.eventId()
                && out.site().equals(source.key()) && in.site().equals(vacant.key())
                && ledger.residenceChanges(tick, tick, second.nextCursor(), 1).gap(), "move pagination");
        SectResidences now = saved.residences(tick).orElseThrow();
        test.assertTrue(now.site(source.key()).orElseThrow().occupant().isEmpty()
                && now.forSect(sect).orElseThrow().key().equals(vacant.key())
                && saved.residenceHistory(sect).getFirst().toEvent().orElseThrow() == in.eventId()
                && saved.residenceHistory(sect).equals(branch.residenceHistory(sect))
                && saved.objectChanges(0, 1).equals(lives), "move restore");
    }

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
        long tick = ledger.session().settledThrough();
        SectResidences snapshot = ledger.residences(tick).orElseThrow();
        SectResidences.Residence vacant = snapshot.forSect(ruin.lastHolder().id()).orElseThrow();
        test.assertTrue(vacant.occupant().isEmpty() && vacant.effectiveTick() == ruin.lastHolder().death(),
                "incorrect vacancy date");
        test.assertTrue(ledger.residences(tick + 1).isEmpty(), "unsettled occupancy exposed");
        SectResidences restored = new Ledger(ledger.snapshot()).residences(tick).orElseThrow();
        for (SectSite.Holding holding : holdings) {
            SectResidences.Residence entry = snapshot.site(holding.site().key()).orElseThrow();
            test.assertTrue(entry.equals(restored.forSect(holding.lastHolder().id()).orElseThrow()),
                    "residence changed on restore");
            test.assertTrue(entry.occupant().equals(Optional.of(holding.lastHolder().id())
                    .filter(ignored -> holding.lastHolder().alive())), "wrong occupant");
        }
        verifyMigration(test, ledger, plan, holdings, vacant, tick);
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
