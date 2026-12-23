package com.iafenvoy.causalitytest.probe;

import com.google.gson.JsonParser;
import com.iafenvoy.causality.BookIndex;
import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.WorldObject;
import com.iafenvoy.causality.runtime.Books;
import com.iafenvoy.causality.runtime.GraphExport;
import com.iafenvoy.causality.runtime.Ledger;
import com.iafenvoy.causality.runtime.Program;

import net.minecraft.gametest.framework.*;
import net.minecraft.resources.Identifier;

import java.util.*;

final class HistoryTests {
    static void civilization(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var p = Program.load(server.registryAccess(), Identifier.parse("example:civilization"));
        var l = new Ledger();
        l.bind("example:civilization", p.version());
        long start = System.nanoTime();
        l.bootstrap(p, 42);
        long elapsed = System.nanoTime() - start;
        var anchor = l.snapshot();
        var all = l.objects(p, true);
        var live = l.objects(p, false);
        test.assertTrue(
                l.time() == 0
                        && l.pending() == 1 + live.size()
                        && l.calendar().changes().size() > 1,
                "history did not reach origin");
        test.assertTrue(
                all.size() > 12 && !live.isEmpty() && live.size() <= 24 && all.size() > live.size(),
                "lifecycle");
        test.assertTrue(
                all.stream().anyMatch(o -> !o.parent().isEmpty())
                        && all.stream().anyMatch(o -> o.relations().containsValue("ally")),
                "missing relationships");
        test.assertTrue(
                all.stream().map(WorldObject::name).distinct().count() == all.size(),
                "duplicate object name");
        var dead = all.stream().filter(o -> !o.alive()).findFirst().orElseThrow();
        var events = l.objectHistory(dead.id(), Long.MAX_VALUE, 512);
        test.assertTrue(
                events.contains(dead.origin()) && events.getFirst() == dead.lastEvent(),
                "missing object lineage");
        var archive =
                l.read(
                        new BookIndex(Identifier.parse("example:civilization"), Long.MIN_VALUE, 0),
                        p.history());
        test.assertTrue(
                !archive.isEmpty() && archive.stream().noneMatch(x -> x.contains("{")),
                "unexpanded chronicle");
        var book = new BookIndex(Identifier.parse("example:civilization"), Long.MIN_VALUE, 0);
        var english = l.read(book, p.history(), "en_us");
        test.assertTrue(!english.equals(archive) && new Ledger(anchor).read(book, p.history(), "en_us").equals(english), "frozen name translations");
        test.assertTrue(l.calendar().changes().stream().allMatch(c -> c.generated().frozen().localized("zh_cn").equals(c.era().name())), "era snapshot");
        var other = new Ledger();
        other.bind("example:civilization", p.version());
        other.bootstrap(p, 42);
        test.assertTrue(anchor.equals(other.snapshot()), "history replay drift");
        long restore = System.nanoTime();
        var restored = new Ledger(anchor);
        restore = System.nanoTime() - restore;
        var preview = new Ledger(anchor);
        preview.explain(p, Ledger.Origin.WORLD, "example:replace", null);
        test.assertTrue(preview.snapshot().equals(anchor), "dry run changed committed names");
        var control = new Ledger(anchor);
        for (var trial : List.of(preview, control)) trial.fire(p, Ledger.Origin.WORLD, "example:replace", null);
        test.assertTrue(preview.objects(p, true).size() > all.size() && preview.snapshot().equals(control.snapshot()), "reservation leaked from preview");
        var branch = new Ledger(anchor);
        branch.fire(p, Ledger.Origin.WORLD, "example:disaster", null);
        test.assertTrue(
                !branch.objects(p, false).equals(live)
                        && new Ledger(anchor).objects(p, false).equals(live),
                "branch leaked through anchor");
        var seedB = new Ledger();
        seedB.bootstrap(p, 43);
        test.assertTrue(
                !seedB.objects(p, true).equals(all), "different seeds produced same history");
        long serial = l.serial();
        long jump = System.nanoTime();
        l.skip(p.calendar().duration("10000y"));
        for (int i = 0; i < 500 && l.skipping(); i++) l.tick(p);
        jump = System.nanoTime() - jump;
        test.assertTrue(
                !l.skipping()
                        && l.pending() == l.objects(p, false).size()
                        && l.trace(serial + 1).contains("example:arrive"),
                "cross-T0 appointment");
        for (int part = 0; part < 10; part++) {
            restored.skip(p.calendar().duration("1000y"));
            for (int i = 0; i < 100 && restored.skipping(); i++) restored.tick(p);
        }
        test.assertTrue(
                restored.snapshot().equals(l.snapshot()), "split skip differs from long skip");
        for (var o : all)
            if (!o.alive())
                test.assertTrue(l.object(p, o.id()).orElseThrow().equals(o), "tombstone mutated");
        for (long id = 1; id <= l.serial(); id++)
            for (long source : l.causes(id))
                test.assertTrue(source > 0 && source < id, "invalid dependency");
        try {
            var out = new java.io.ByteArrayOutputStream();
            net.minecraft.nbt.NbtIo.writeCompressed(anchor, out);
            var file =
                    GraphExport.write(
                            l.snapshot(),
                            "Civilization",
                            server.getServerDirectory().resolve("civilization-graphs"));
            var graph = JsonParser.parseString(java.nio.file.Files.readString(file)).getAsJsonObject();
            test.assertTrue(graph.getAsJsonObject("names").size() >= all.size() && graph.has("dates"), "missing name dictionary");
            test.assertTrue(graph.getAsJsonArray("nodes").asList().stream().map(e -> e.getAsJsonObject())
                    .anyMatch(n -> n.has("title") && n.getAsJsonObject("variants").getAsJsonObject("en_us").has("title")), "missing localized titles");
            Causality.LOGGER.info(
                    "Civilization history={}ms events={} objects={} alive={} eras={} bytes={}"
                            + " restore={}us skip={}ms total={} file={}",
                    elapsed / 1000000,
                    serial,
                    all.size(),
                    live.size(),
                    other.calendar().changes().size(),
                    out.size(),
                    restore / 1000,
                    jump / 1000000,
                    l.serial(),
                    file);
        } catch (java.io.IOException ex) {
            throw new java.io.UncheckedIOException(ex);
        }
        test.succeed();
    }

    static void growth(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var p = Program.load(server.registryAccess(), Identifier.parse("example:civilization"));
        // A fresh isolated ledger exercises the same rules without the historical bootstrap.
        var l = new Ledger();
        l.fire(p, Ledger.Origin.WORLD, "example:rise", null);
        long year = p.calendar().ticksPerYear();
        l.skip(year / 2);
        l.tick(p);
        l.fire(p, Ledger.Origin.WORLD, "example:grant", null);
        l.skip(year / 2 - 1);
        l.tick(p);
        var o = l.object(p, "1").orElseThrow();
        test.assertTrue(
                o.stats().get("wealth") == 4498 && l.pending() == 1, "growth crossed early");
        var copy = new Ledger(l.snapshot());
        l.tick(p);
        copy.skip(1);
        copy.tick(p);
        test.assertTrue(
                l.snapshot().equals(copy.snapshot()) && l.time() == year && l.pending() == 1,
                "boundary replay drift");
        test.assertTrue(
                l.object(p, "1").orElseThrow().stats().get("wealth") == 2000
                        && l.causes(l.serial()).contains(2L),
                "missed exact threshold");
        test.succeed();
    }

    static void books(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var plan = Program.load(server.registryAccess(), Identifier.parse("example:cup"));
        var ledger = new Ledger();
        ledger.bootstrap(plan, 23);
        var catalog = plan.history();
        var author = Identifier.parse("example:boatman");
        var dynamic = new BookIndex(author, -2400, 0);
        var copy =
                dynamic.apply(
                        new net.minecraft.world.item.ItemStack(
                                net.minecraft.world.item.Items.PAPER));
        test.assertTrue(
                copy.get(BookIndex.TYPE.get()).equals(dynamic)
                        && !copy.has(
                                net.minecraft.core.component.DataComponents.WRITTEN_BOOK_CONTENT),
                "component-only external item");
        var ops =
                server.registryAccess()
                        .createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE);
        var codec = net.minecraft.world.item.ItemStack.CODEC;
        var encoded = codec.encodeStart(ops, copy).getOrThrow();
        test.assertTrue(
                codec.parse(ops, encoded).getOrThrow().get(BookIndex.TYPE.get()).equals(dynamic)
                        && !encoded.toString().contains("渡口"),
                "stack roundtrip");
        test.assertTrue(
                BookIndex.CODEC
                        .parse(
                                ops,
                                JsonParser.parseString(
                                        "{\"author\":\"example:boatman\",\"from\":2,\"to\":1}"))
                        .error()
                        .isPresent(),
                "inverted interval");
        var loan =
                Books.issue(catalog, ledger, author.toString(), 1, true).get(BookIndex.TYPE.get());
        var actor = new Ledger.Origin(new UUID(2, 7), "Test", "minecraft:overworld", 0, 0);
        ledger.rename(actor.actor(), "青舟");
        ledger.fire(plan, actor, "example:enter", null);
        ledger.rename(actor.actor(), "新名");
        test.assertTrue(
                ledger.read(loan, catalog).size() == 1 && ledger.read(dynamic, catalog).size() == 2,
                "same tick edition");
        test.assertTrue(
                ledger.read(new BookIndex(author, 0, 0), catalog)
                        .equals(List.of("有人说，青舟 也来渡口试船了。")),
                "attribution / point window");
        test.assertTrue(
                ledger.read(new BookIndex(author, -120, -120), catalog).isEmpty(),
                "unpublished chapter leaked");
        for (int i = 0; i < 70; i++) {
            ledger.fire(plan, actor, "example:leave", null);
            ledger.fire(plan, actor, "example:enter", null);
        }
        String oldTrace = ledger.trace(2);
        var snapshot = ledger.snapshot();
        test.assertTrue(
                snapshot.contains("journal_1") && !snapshot.contains("event_1"), "unsealed tail");
        var restored = new Ledger(snapshot);
        test.assertTrue(oldTrace.equals(restored.trace(2)), "compressed trace drift");
        test.assertTrue(
                restored.read(dynamic, catalog).size() == 64
                        && restored.read(
                                                new BookIndex(
                                                        author,
                                                        -2400,
                                                        0,
                                                        Long.MAX_VALUE,
                                                        2,
                                                        Long.MAX_VALUE),
                                                catalog)
                                        .size()
                                == 8,
                "pagination");
        for (int i = 0; i < 2400; i++) restored.tick(plan);
        test.assertTrue(
                restored.read(loan, catalog).isEmpty()
                        && restored.read(dynamic, catalog).size() == 64,
                "loan boundary");
        test.succeed();
    }
}
