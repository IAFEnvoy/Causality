package com.iafenvoy.causalitytest.probe;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.data.history.Almanac;
import com.iafenvoy.causality.data.history.BookIndex;
import com.iafenvoy.causality.registry.CausalityDataComponents;
import com.iafenvoy.causality.registry.CausalityResourceKeys;
import com.iafenvoy.causality.runtime.engine.Ledger;
import com.iafenvoy.causality.runtime.engine.Program;
import com.iafenvoy.causality.runtime.history.Books;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.RegistryAccess;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.util.*;

final class EventTests {
    static void run(GameTestHelper test) {
        test.assertTrue(Causality.validate("阿·明", 16).equals("阿·明"), "middle dot");
        RegistryAccess.Frozen lookup = test.getLevel().getServer().registryAccess();
        lookup.lookupOrThrow(CausalityResourceKeys.HISTORY);
        lookup.lookupOrThrow(CausalityResourceKeys.SIMULATION);
        lookup.lookupOrThrow(CausalityResourceKeys.EVENT);
        JsonObject profile = TestProgram.profile(lookup);
        if (Boolean.getBoolean("causality.testTutorial")) {
            Program tutorial = Program.load(lookup, Identifier.parse("example:tutorial"));
            Causality.LOGGER.info("Verified tutorial registry references: {}", tutorial.version());
            Program.Result first = tutorial.evaluate(Map.of(), "causality:player_ready");
            test.assertTrue(
                    first.trace().equals(List.of("example:first_visit#mark_first_visit")),
                    "tutorial triggered");
            test.assertTrue(
                    tutorial.evaluate(first.facts(), "causality:player_ready").trace().isEmpty(),
                    "no repeats");
        }
        profile.getAsJsonArray("entries").add("example:visit");
        JsonObject event =
                JsonParser.parseString(
                                """
                                {"scope":{"kind":"player"},"facts":{"seen":false},"rules":[{"id":"first","on":"causality:player_ready","when":{"type":"causality:fact","fact":"seen","value":false},"then":[{"type":"causality:set","fact":"seen","value":true},{"type":"causality:emit","signal":"example:after"}]},{"id":"listen","on":"example:after","when":{"type":"causality:fact","fact":"seen","value":true},"then":[{"type":"causality:set","fact":"seen","value":true}]}]}
                                """)
                        .getAsJsonObject();
        Program plan = TestProgram.compile(profile, event);
        JsonObject explicit = profile.deepCopy();
        explicit.add("choices", new JsonArray());
        test.assertTrue(plan.version().equals(TestProgram.compile(explicit, event).version()), "default changed fingerprint");
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        Ledger ledger = new Ledger();
        ledger.bind("example:test", plan);
        ledger.rename(a, Causality.validate("  沈照雪  ", 16));
        ledger.ready(plan, a, "A");
        ledger.rename(a, "归舟");
        Ledger restored = new Ledger(ledger.snapshot());
        restored.ready(plan, a, "A");
        test.assertTrue(restored.count(a) == 2 && restored.count(b) == 0, "chain and isolation");
        test.assertTrue(restored.credit(plan, a, "A").equals("归舟"), "name persisted");
        test.assertTrue(
                restored.snapshot()
                        .getCompoundOrEmpty("journal").getListOrEmpty("tail").getCompoundOrEmpty(0)
                        .getStringOr("credit", "")
                        .equals("沈照雪"),
                "immutable credit");
        event.getAsJsonArray("rules")
                .get(1)
                .getAsJsonObject()
                .getAsJsonArray("then")
                .add(JsonParser.parseString("{\"type\":\"causality:emit\",\"signal\":\"example:after\"}"));
        try {
            restored.validateVersion(TestProgram.compile(profile, event).version());
            test.fail("Accepted changed rules");
        } catch (IllegalStateException expected) {
            test.assertTrue(restored.profile("").equals("example:test"), "profile remains bound");
        }
        try {
            restored.ready(TestProgram.compile(profile, event), b, "B");
            test.fail("Expected cycle rejection");
        } catch (IllegalStateException expected) {
            test.assertTrue(restored.count(b) == 0, "cycle rollback");
        }
        test.succeed();
    }

    static void festival(GameTestHelper test) {
        MinecraftServer server = test.getLevel().getServer();
        Program plan = Program.load(server.registryAccess(), Identifier.parse("example:festival"));
        Almanac history = plan.history();
        test.assertTrue(
                history.generate(91, 1, 1).equals(history.generate(91, 4, 8)),
                "parallel history drift");
        Ledger ledger = new Ledger();
        ledger.bootstrap(plan, 91);
        CompoundTag anchor = ledger.snapshot();
        ledger.bootstrap(plan, 92);
        test.assertTrue(ledger.snapshot().equals(anchor) && ledger.pending() == 1, "T0 repeated");
        BookIndex book = Books.print(history, ledger).get(CausalityDataComponents.BOOK_INDEX.get());
        test.assertTrue(
                book != null
                        && ledger.read(book, history).size() == 2
                        && ledger.read(book, history)
                                .getFirst()
                                .equals(history.generate(91, 2, 2).getFirst().choice().text()),
                "wrong edition");
        Ledger cancelled = new Ledger(anchor);
        cancelled.fire(plan, Ledger.Origin.WORLD, "example:storm", null);
        Ledger late = new Ledger(anchor);
        late.fire(plan, Ledger.Origin.WORLD, "example:delay", null);
        Ledger replay = new Ledger(anchor);
        for (int i = 0; i < 1200; i++) {
            ledger.tick(plan);
            replay.tick(plan);
            late.tick(plan);
            cancelled.tick(plan);
            if (i == 599) replay = new Ledger(replay.snapshot());
        }
        test.assertTrue(
                ledger.pending() == 0 && replay.snapshot().equals(ledger.snapshot()),
                "timer replay drift");
        test.assertTrue(
                ledger.trace(6).contains("result") && ledger.trace(7).contains("parent:6L"),
                "result/causal chain: " + ledger.trace(7));
        test.assertTrue(
                late.pending() == 1
                        && cancelled.pending() == 0
                        && cancelled.trace(6).contains("cancelled"),
                "incorrect cancellation or replacement");
        for (int i = 0; i < 1200; i++) late.tick(plan);
        test.assertTrue(
                late.pending() == 0 && late.trace(7).contains("result"), "postponed final missing");
        test.succeed();
    }

    static void cup(GameTestHelper test) {
        MinecraftServer server = test.getLevel().getServer();
        Program p = Program.load(server.registryAccess(), Identifier.parse("example:cup"));
        test.assertTrue(
                !p.choices().contains("example:race") && p.triggers().size() == 1,
                "exposed private input");
        Ledger ledger = new Ledger();
        ledger.bootstrap(p, 45);
        BookIndex oldBook = Books.print(p.history(), ledger).get(CausalityDataComponents.BOOK_INDEX.get());
        ArrayList<Ledger.Origin> players = new ArrayList<>();
        for (int i = 1; i <= 4; i++)
            players.add(new Ledger.Origin(new UUID(0, i), "P" + i, "minecraft:overworld", 0, 0));
        for (int i = 0; i < 3; i++) ledger.fire(p, players.get(i), "example:enter", null);
        long before = ledger.serial();
        ledger.fire(p, players.getFirst(), "example:enter", null);
        test.assertTrue(ledger.serial() == before, "duplicate registration");
        for (int i = 0; i < 1200; i++) ledger.tick(p);
        test.assertTrue(
                ledger.pending() == 1 && ledger.trace(ledger.serial()).contains("extended"),
                "extension missing");
        Ledger cancelled = new Ledger(ledger.snapshot());
        ledger.fire(p, players.getLast(), "example:enter", null);
        for (int i = 0; i < 1600; i++) {
            ledger.tick(p);
            cancelled.tick(p);
            if (i == 1399) ledger = new Ledger(ledger.snapshot());
        }
        test.assertTrue(
                cancelled.trace(cancelled.serial()).contains("cancelled"),
                "short roster should cancel");
        CompoundTag state = ledger.snapshot().getCompoundOrEmpty("facts");
        test.assertTrue(
                state.getCompoundOrEmpty("numbers").getIntOr("world|example:cup#round", 0) == 3
                        && state.getCompoundOrEmpty("texts").getStringOr("world|example:cup#phase", "").equals("finished"),
                "three rounds");
        BookIndex edition = Books.print(p.history(), ledger).get(CausalityDataComponents.BOOK_INDEX.get());
        test.assertTrue(
                ledger.read(oldBook, p.history()).size() == 2
                        && ledger.read(edition, p.history()).size() == 8,
                "edition drift");
        FakePlayer mock =
                new FakePlayer(
                        test.getLevel(),
                        new GameProfile(UUID.randomUUID(), "test-inventory"));
        Ledger.Origin origin = new Ledger.Origin(mock.getUUID(), "Mock", "minecraft:overworld", 0, 0);
        CompoundTag snapshot = ledger.snapshot();
        snapshot.getCompoundOrEmpty("facts").getCompoundOrEmpty("texts")
                .putString("world|example:cup#players", "!" + mock.getUUID() + ":99:0");
        Ledger winner = new Ledger(snapshot);
        winner.fire(p, origin, "example:claim", mock);
        Ledger restored = new Ledger(winner.snapshot());
        restored.fire(p, origin, "example:claim", mock);
        test.assertTrue(
                winner.serial() == restored.serial()
                        && mock.getInventory().countItem(Items.GOLD_INGOT)
                                == 1,
                "duplicate or missing award");
        test.succeed();
    }

    static void escrow(GameTestHelper test) {
        MinecraftServer server = test.getLevel().getServer();
        Program plan = Program.load(server.registryAccess(), Identifier.parse("example:paid"));
        Ledger ledger = new Ledger();
        ledger.bootstrap(plan, 23);
        FakePlayer mock =
                new FakePlayer(
                        test.getLevel(),
                        new GameProfile(UUID.randomUUID(), "test-inventory"));
        Ledger.Origin who = new Ledger.Origin(mock.getUUID(), "Mock", "minecraft:overworld", 0, 0);
        CompoundTag before = ledger.snapshot();
        try {
            ledger.fire(plan, who, "example:enter", mock);
            test.fail("free entry");
        } catch (IllegalStateException expected) {
            test.assertTrue(before.equals(ledger.snapshot()), "unpaid entry mutated state");
        }
        Item coin = Items.EMERALD;
        mock.getInventory().add(new ItemStack(coin, 4));
        ledger.fire(plan, who, "example:enter", mock);
        ledger.fire(plan, who, "example:enter", mock);
        test.assertTrue(mock.getInventory().countItem(coin) == 2, "duplicate charge");
        ledger.fire(plan, who, "example:leave", mock);
        ledger.fire(plan, who, "example:enter", mock);
        test.assertTrue(mock.getInventory().countItem(coin) == 0, "wrong balance");
        for (int i = 0; i < 2400; i++) ledger.tick(plan);
        Ledger refund = new Ledger(ledger.snapshot());
        test.assertTrue(
                refund.withdrawRefund(mock) == 4
                        && new Ledger(refund.snapshot()).withdrawRefund(mock) == 0,
                "refund not exact");
        test.succeed();
    }
}
