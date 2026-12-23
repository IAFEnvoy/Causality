package com.iafenvoy.causalitytest.probe;

import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.SectSite;
import com.iafenvoy.causality.runtime.Frames;
import com.iafenvoy.causality.runtime.Ledger;
import com.iafenvoy.causality.runtime.Program;
import com.iafenvoy.mxt.sect.api.*;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;

import java.util.*;

final class AtlasTest {
    static void lineage(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var plan = Program.load(server.registryAccess(), Identifier.parse("example:lineage"));
        var ledger = new Ledger();
        ledger.bootstrapWorld(plan);
        var rows = ledger.sects(plan);
        Causality.LOGGER.info("Sect lineage: {} records", rows.size());
        var sites =
                rows.stream()
                        .map(SectSite.Occupancy::site)
                        .filter(Objects::nonNull)
                        .distinct()
                        .toList();
        test.assertTrue(sites.size() >= 2, "expected multiple Sect sites");
        test.assertTrue(
                rows.stream().filter(r -> !r.sect().alive()).count() == 2,
                "prehistory retirements");
        test.assertTrue(
                rows.stream().anyMatch(r -> r.state().equals("VIRTUAL")), "independent foundation");
        test.assertTrue(
                rows.stream().anyMatch(r -> r.site() != null && !r.sect().parent().isEmpty()),
                "site succession");
        test.assertTrue(
                ledger.holdings(plan).stream().filter(h -> h.use() == SectSite.Use.RUIN).count()
                        == 1,
                "incorrect ruin count");
        SiteChecks.verify(test, ledger, plan);
        var replay = new Ledger();
        replay.bootstrap(plan, server.overworld().getSeed(), sites.reversed());
        test.assertTrue(replay.sects(plan).equals(rows), "survey order changed history");
        var restored = new Ledger(ledger.snapshot());
        long before = restored.serial();
        restored.survey(
                plan,
                sites.stream()
                        .map(r -> new SectSite(r.key(), r.name(), r.tier(), true, r.origin()))
                        .toList());
        restored.survey(plan, sites);
        restored.survey(plan, List.of());
        test.assertTrue(
                restored.serial() == before
                        && restored.objects(plan, true).equals(ledger.objects(plan, true)),
                "resurrected a dead sect");
        test.assertTrue(
                restored.sects(plan).stream()
                        .allMatch(r -> r.site() == null || r.site().generated()),
                "lost generated status");
        restored.fire(plan, Ledger.Origin.WORLD, "example:found", null);
        test.assertTrue(restored.sects(plan).size() == rows.size() + 1, "post-start foundation");
        restored.discover(plan, "continent:remote_test");
        var supplement = restored.regionalHistory("continent:remote_test").orElseThrow();
        test.assertTrue(!supplement.entities().isEmpty(), "missing local ruins");
        // Both branches represent a world that has been entered; skip() also calls begin().
        restored.skip(1);
        restored.cancelSkip();
        Ledger skipped = new Ledger(restored.snapshot());
        long serial = restored.serial();
        skipped.skip(201);
        for (int i = 0; i < 500 && skipped.time() < 201; i++) skipped.tick(plan);
        for (int i = 0; i < 500 && restored.time() < 201; i++) restored.tick(plan);
        test.assertTrue(skipped.time() == 201 && skipped.serial() > serial && skipped.snapshot().equals(restored.snapshot()),
                "offline continent skip or persisted geography diverged");
        test.succeed();
    }

    static void run(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var level =
                java.util.stream.StreamSupport.stream(server.getAllLevels().spliterator(), false)
                        .filter(SectApi::supports)
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException("No Sect generator"));
        var plan = Program.load(server.registryAccess(), Identifier.parse("example:atlas"));
        var id = SectApi.plateAt(level, 0, 0).orElseThrow();
        var info = SectApi.continent(level, id).orElseThrow();
        var domains = SectApi.domains(level, id);
        var frames = new Frames();
        test.runAfterDelay(
                1,
                new Runnable() {
                    Ledger ledger;
                    DomainInfo domain;
                    Ledger.Origin point;
                    boolean again;

                    public void run() {
                        if (!domains.isDone()) {
                            test.runAfterDelay(1, this::run);
                            return;
                        }
                        if (ledger == null) {
                            domain = domains.getNow(List.of()).getFirst();
                            int x = (int) domain.centerX(), z = (int) domain.centerZ();
                            point =
                                    new Ledger.Origin(
                                            null,
                                            "",
                                            level.dimension().identifier().toString(),
                                            Math.floorDiv(x, 16),
                                            Math.floorDiv(z, 16),
                                            null,
                                            x,
                                            z);
                            var original = new Ledger();
                            original.bootstrap(plan, 42);
                            frames.submit(original, plan, List.of(point, point));
                            frames.commit(original, plan);
                            ledger = new Ledger(original.snapshot());
                        }
                        if (!frames.commit(ledger, plan)) {
                            test.runAfterDelay(1, this::run);
                            return;
                        }
                        test.assertTrue(
                                ledger.pending() == 3,
                                "expected continent, domain and local, got " + ledger.pending());
                        ledger = new Ledger(ledger.snapshot());
                        for (int i = 0; i < 8 && ledger.pending() > 0; i++) ledger.tick(plan);
                        test.assertTrue(
                                ledger.serial() == 4 && ledger.objects(plan, false).size() == 1,
                                "duplicate survey");
                        test.assertTrue(
                                ledger.objects(plan, false)
                                        .getFirst()
                                        .region()
                                        .equals(domain.name().localized("zh_cn")),
                                "domain name drift");
                        if (!again) {
                            again = true;
                            frames.submit(ledger, plan, List.of(point));
                            test.runAfterDelay(1, this::run);
                            return;
                        }
                        Causality.LOGGER.info(
                                "Atlas test {} {} {} @ {},{}",
                                level.dimension().identifier(),
                                info.name().localized("zh_cn"),
                                domain.name().localized("zh_cn"),
                                point.blockX(),
                                point.blockZ());
                        frames.close();
                        test.succeed();
                    }
                });
    }
}
