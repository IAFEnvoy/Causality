package com.iafenvoy.causalitytest.probe;

import com.google.gson.JsonParser;
import com.iafenvoy.causality.BookIndex;
import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.registry.CausalityResourceKeys;
import com.iafenvoy.causality.runtime.Books;
import com.iafenvoy.causality.runtime.Ledger;
import com.iafenvoy.causality.runtime.Program;

import net.minecraft.gametest.framework.*;
import net.minecraft.resources.Identifier;

import java.util.*;

final class EventTests {
    static void run(GameTestHelper test) {
        test.assertTrue(Causality.validate("阿·明", 16).equals("阿·明"), "middle dot");
        var lookup = test.getLevel().getServer().registryAccess();
        lookup.lookupOrThrow(CausalityResourceKeys.HISTORY);
        lookup.lookupOrThrow(CausalityResourceKeys.SIMULATION);
        lookup.lookupOrThrow(CausalityResourceKeys.EVENT);
        var profile = TestProgram.profile(lookup);
        if (Boolean.getBoolean("causality.testTutorial")) {
            var tutorial = Program.load(lookup, Identifier.parse("example:tutorial"));
            Causality.LOGGER.info("Verified tutorial registry references: {}", tutorial.version());
            var first = tutorial.evaluate(Map.of(), "causality:player_ready");
            test.assertTrue(
                    first.trace().equals(List.of("example:first_visit#mark_first_visit")),
                    "tutorial triggered");
            test.assertTrue(
                    tutorial.evaluate(first.facts(), "causality:player_ready").trace().isEmpty(),
                    "no repeats");
        }
        profile.getAsJsonArray("entries").add("example:visit");
        var event =
                JsonParser.parseString(
                                """
                                {"scope":{"kind":"player"},"facts":{"seen":false},"rules":[{"id":"first","on":"causality:player_ready","when":{"type":"causality:fact","value":["seen",false]},"then":[{"type":"causality:set","value":["seen",true]},{"type":"causality:emit","value":"example:after"}]},{"id":"listen","on":"example:after","when":{"type":"causality:fact","value":["seen",true]},"then":[{"type":"causality:set","value":["seen",true]}]}]}
                                """)
                        .getAsJsonObject();
        var plan = TestProgram.compile(profile, event);
        var explicit = profile.deepCopy();
        explicit.add("choices", new com.google.gson.JsonArray());
        test.assertTrue(plan.version().equals(TestProgram.compile(explicit, event).version()), "default changed fingerprint");
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        Ledger ledger = new Ledger();
        ledger.bind("example:test", plan.version());
        ledger.rename(a, Causality.validate("  沈照雪  ", 16));
        ledger.ready(plan, a, "A");
        ledger.rename(a, "归舟");
        var restored = new Ledger(ledger.snapshot());
        restored.ready(plan, a, "A");
        test.assertTrue(restored.count(a) == 2 && restored.count(b) == 0, "chain and isolation");
        test.assertTrue(restored.credit(plan, a, "A").equals("归舟"), "name persisted");
        test.assertTrue(
                restored.snapshot()
                        .getCompoundOrEmpty("event_1")
                        .getStringOr("credit", "")
                        .equals("沈照雪"),
                "immutable credit");
        event.getAsJsonArray("rules")
                .get(1)
                .getAsJsonObject()
                .getAsJsonArray("then")
                .add(JsonParser.parseString("{\"type\":\"causality:emit\",\"value\":\"example:after\"}"));
        try {
            restored.bind("example:test", TestProgram.compile(profile, event).version());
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
        var server = test.getLevel().getServer();
        var plan = Program.load(server.registryAccess(), Identifier.parse("example:festival"));
        var history = plan.history();
        test.assertTrue(
                history.generate(91, 1, 1).equals(history.generate(91, 4, 8)),
                "parallel history drift");
        var ledger = new Ledger();
        ledger.bootstrap(plan, 91);
        var anchor = ledger.snapshot();
        ledger.bootstrap(plan, 92);
        test.assertTrue(ledger.snapshot().equals(anchor) && ledger.pending() == 1, "T0 repeated");
        var book = Books.print(history, ledger).get(BookIndex.TYPE.get());
        test.assertTrue(
                book != null
                        && ledger.read(book, history).size() == 2
                        && ledger.read(book, history)
                                .getFirst()
                                .equals(history.generate(91, 2, 2).getFirst().choice().text()),
                "wrong edition");
        var cancelled = new Ledger(anchor);
        cancelled.fire(plan, Ledger.Origin.WORLD, "example:storm", null);
        var late = new Ledger(anchor);
        late.fire(plan, Ledger.Origin.WORLD, "example:delay", null);
        var replay = new Ledger(anchor);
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
        var server = test.getLevel().getServer();
        var p = Program.load(server.registryAccess(), Identifier.parse("example:cup"));
        test.assertTrue(
                !p.choices().contains("example:race") && p.triggers().size() == 1,
                "exposed private input");
        var ledger = new Ledger();
        ledger.bootstrap(p, 45);
        var oldBook = Books.print(p.history(), ledger).get(BookIndex.TYPE.get());
        var players = new ArrayList<Ledger.Origin>();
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
        var cancelled = new Ledger(ledger.snapshot());
        ledger.fire(p, players.getLast(), "example:enter", null);
        for (int i = 0; i < 1600; i++) {
            ledger.tick(p);
            cancelled.tick(p);
            if (i == 1399) ledger = new Ledger(ledger.snapshot());
        }
        test.assertTrue(
                cancelled.trace(cancelled.serial()).contains("cancelled"),
                "short roster should cancel");
        var state = ledger.snapshot().getCompoundOrEmpty("state");
        test.assertTrue(
                state.getIntOr("world|example:cup#round", 0) == 3
                        && state.getStringOr("world|example:cup#phase", "").equals("finished"),
                "three rounds");
        var edition = Books.print(p.history(), ledger).get(BookIndex.TYPE.get());
        test.assertTrue(
                ledger.read(oldBook, p.history()).size() == 2
                        && ledger.read(edition, p.history()).size() == 8,
                "edition drift");
        var mock =
                new net.neoforged.neoforge.common.util.FakePlayer(
                        test.getLevel(),
                        new com.mojang.authlib.GameProfile(UUID.randomUUID(), "test-inventory"));
        var origin = new Ledger.Origin(mock.getUUID(), "Mock", "minecraft:overworld", 0, 0);
        var snapshot = ledger.snapshot();
        snapshot.getCompoundOrEmpty("state")
                .putString("world|example:cup#players", "!" + mock.getUUID() + ":99:0");
        var winner = new Ledger(snapshot);
        winner.fire(p, origin, "example:claim", mock);
        var restored = new Ledger(winner.snapshot());
        restored.fire(p, origin, "example:claim", mock);
        test.assertTrue(
                winner.serial() == restored.serial()
                        && mock.getInventory().countItem(net.minecraft.world.item.Items.GOLD_INGOT)
                                == 1,
                "duplicate or missing award");
        test.succeed();
    }

    static void escrow(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var plan = Program.load(server.registryAccess(), Identifier.parse("example:paid"));
        var ledger = new Ledger();
        ledger.bootstrap(plan, 23);
        var mock =
                new net.neoforged.neoforge.common.util.FakePlayer(
                        test.getLevel(),
                        new com.mojang.authlib.GameProfile(UUID.randomUUID(), "test-inventory"));
        var who = new Ledger.Origin(mock.getUUID(), "Mock", "minecraft:overworld", 0, 0);
        var before = ledger.snapshot();
        try {
            ledger.fire(plan, who, "example:enter", mock);
            test.fail("free entry");
        } catch (IllegalStateException expected) {
            test.assertTrue(before.equals(ledger.snapshot()), "unpaid entry mutated state");
        }
        var coin = net.minecraft.world.item.Items.EMERALD;
        mock.getInventory().add(new net.minecraft.world.item.ItemStack(coin, 4));
        ledger.fire(plan, who, "example:enter", mock);
        ledger.fire(plan, who, "example:enter", mock);
        test.assertTrue(mock.getInventory().countItem(coin) == 2, "duplicate charge");
        ledger.fire(plan, who, "example:leave", mock);
        ledger.fire(plan, who, "example:enter", mock);
        test.assertTrue(mock.getInventory().countItem(coin) == 0, "wrong balance");
        for (int i = 0; i < 2400; i++) ledger.tick(plan);
        var refund = new Ledger(ledger.snapshot());
        test.assertTrue(
                refund.withdrawRefund(mock) == 4
                        && new Ledger(refund.snapshot()).withdrawRefund(mock) == 0,
                "refund not exact");
        test.succeed();
    }
}
