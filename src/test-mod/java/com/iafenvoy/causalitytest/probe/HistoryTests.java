package com.iafenvoy.causalitytest.probe;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.data.history.Almanac;
import com.iafenvoy.causality.data.history.BookIndex;
import com.iafenvoy.causality.data.world.WorldObject;
import com.iafenvoy.causality.registry.CausalityDataComponents;
import com.iafenvoy.causality.runtime.engine.Ledger;
import com.iafenvoy.causality.runtime.engine.Program;
import com.iafenvoy.causality.runtime.history.Books;
import com.iafenvoy.causality.runtime.history.GraphExport;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

final class HistoryTests {
    static void civilization(GameTestHelper test) {
        MinecraftServer server = test.getLevel().getServer();
        Program p = Program.load(server.registryAccess(), Identifier.parse("example:civilization"));
        Ledger l = new Ledger();
        l.bind("example:civilization", p);
        long start = System.nanoTime();
        l.bootstrap(p, 42);
        long elapsed = System.nanoTime() - start;
        CompoundTag anchor = l.snapshot();
        List<WorldObject> all = l.objects(p, true);
        List<WorldObject> live = l.objects(p, false);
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
        WorldObject dead = all.stream().filter(o -> !o.alive()).findFirst().orElseThrow();
        List<Long> events = l.objectHistory(dead.id(), Long.MAX_VALUE, 512);
        test.assertTrue(
                events.contains(dead.origin()) && events.getFirst() == dead.lastEvent(),
                "missing object lineage");
        List<String> archive =
                l.read(
                        new BookIndex(Identifier.parse("example:civilization"), Long.MIN_VALUE, 0),
                        p.history());
        test.assertTrue(
                !archive.isEmpty() && archive.stream().noneMatch(x -> x.contains("{")),
                "unexpanded chronicle");
        BookIndex book = new BookIndex(Identifier.parse("example:civilization"), Long.MIN_VALUE, 0);
        List<String> english = l.read(book, p.history(), "en_us");
        test.assertTrue(!english.equals(archive) && new Ledger(anchor).read(book, p.history(), "en_us").equals(english), "frozen name translations");
        test.assertTrue(l.calendar().changes().stream().allMatch(c -> c.generated().frozen().localized("zh_cn").equals(c.era().name())), "era snapshot");
        Ledger other = new Ledger();
        other.bind("example:civilization", p);
        other.bootstrap(p, 42);
        test.assertTrue(anchor.equals(other.snapshot()), "history replay drift");
        long restore = System.nanoTime();
        Ledger restored = new Ledger(anchor);
        restore = System.nanoTime() - restore;
        Ledger preview = new Ledger(anchor);
        preview.explain(p, Ledger.Origin.WORLD, "example:replace", null);
        test.assertTrue(preview.snapshot().equals(anchor), "dry run changed committed names");
        Ledger control = new Ledger(anchor);
        for (Ledger trial : List.of(preview, control)) trial.fire(p, Ledger.Origin.WORLD, "example:replace", null);
        test.assertTrue(preview.objects(p, true).size() > all.size() && preview.snapshot().equals(control.snapshot()), "reservation leaked from preview");
        Ledger branch = new Ledger(anchor);
        branch.fire(p, Ledger.Origin.WORLD, "example:disaster", null);
        test.assertTrue(
                !branch.objects(p, false).equals(live)
                        && new Ledger(anchor).objects(p, false).equals(live),
                "branch leaked through anchor");
        Ledger seedB = new Ledger();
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
        for (WorldObject o : all)
            if (!o.alive())
                test.assertTrue(l.object(p, o.id()).orElseThrow().equals(o), "tombstone mutated");
        for (long id = 1; id <= l.serial(); id++)
            for (long source : l.causes(id))
                test.assertTrue(source > 0 && source < id, "invalid dependency");
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            NbtIo.writeCompressed(anchor, out);
            Path file =
                    GraphExport.write(
                            l.snapshot(),
                            "Civilization",
                            server.getServerDirectory().resolve("civilization-graphs"));
            JsonObject graph = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            test.assertTrue(graph.getAsJsonObject("names").size() >= all.size() && graph.has("dates"), "missing name dictionary");
            test.assertTrue(graph.getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject)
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
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        test.succeed();
    }

    static void growth(GameTestHelper test) {
        MinecraftServer server = test.getLevel().getServer();
        Program p = Program.load(server.registryAccess(), Identifier.parse("example:civilization"));
        // A fresh isolated ledger exercises the same rules without the historical bootstrap.
        Ledger l = new Ledger();
        l.fire(p, Ledger.Origin.WORLD, "example:rise", null);
        long year = p.calendar().ticksPerYear();
        l.skip(year / 2);
        l.tick(p);
        l.fire(p, Ledger.Origin.WORLD, "example:grant", null);
        l.skip(year / 2 - 1);
        l.tick(p);
        WorldObject o = l.object(p, "1").orElseThrow();
        test.assertTrue(
                o.stats().get("wealth") == 4498 && l.pending() == 1, "growth crossed early");
        Ledger copy = new Ledger(l.snapshot());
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
        MinecraftServer server = test.getLevel().getServer();
        Program plan = Program.load(server.registryAccess(), Identifier.parse("example:cup"));
        Ledger ledger = new Ledger();
        ledger.bootstrap(plan, 23);
        Almanac catalog = plan.history();
        Identifier author = Identifier.parse("example:boatman");
        BookIndex dynamic = new BookIndex(author, -2400, 0);
        ItemStack copy =
                dynamic.apply(
                        new ItemStack(
                                Items.PAPER));
        test.assertTrue(
                copy.get(CausalityDataComponents.BOOK_INDEX.get()).equals(dynamic)
                        && !copy.has(
                                DataComponents.WRITTEN_BOOK_CONTENT),
                "component-only external item");
        RegistryOps<JsonElement> ops =
                server.registryAccess()
                        .createSerializationContext(JsonOps.INSTANCE);
        Codec<ItemStack> codec = ItemStack.CODEC;
        JsonElement encoded = codec.encodeStart(ops, copy).getOrThrow();
        test.assertTrue(
                codec.parse(ops, encoded).getOrThrow().get(CausalityDataComponents.BOOK_INDEX.get()).equals(dynamic)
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
        BookIndex loan =
                Books.issue(catalog, ledger, author.toString(), 1, true).get(CausalityDataComponents.BOOK_INDEX.get());
        Ledger.Origin actor = new Ledger.Origin(new UUID(2, 7), "Test", "minecraft:overworld", 0, 0);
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
        CompoundTag snapshot = ledger.snapshot();
        test.assertTrue(
                !snapshot.getCompoundOrEmpty("journal").getListOrEmpty("blocks").isEmpty()
                        && snapshot.getCompoundOrEmpty("journal").getListOrEmpty("tail").size() == ledger.serial() % 128, "unsealed tail");
        Ledger restored = new Ledger(snapshot);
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
