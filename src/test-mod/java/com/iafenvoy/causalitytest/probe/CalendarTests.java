package com.iafenvoy.causalitytest.probe;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.iafenvoy.causality.data.calendar.CalendarInterval;
import com.iafenvoy.causality.data.calendar.EraReform;
import com.iafenvoy.causality.data.calendar.WorldCalendar;
import com.iafenvoy.causality.runtime.engine.Ledger;
import com.iafenvoy.causality.runtime.engine.Program;
import com.iafenvoy.causality.runtime.history.GraphExport;
import com.iafenvoy.saturn.data.naming.NamePool;
import net.minecraft.core.RegistryAccess;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

final class CalendarTests {
    static void gregorian(GameTestHelper test) {
        RegistryAccess.Frozen lookup = test.getLevel().getServer().registryAccess();
        Program plan = Program.load(lookup, Identifier.parse("example:gregorian"));
        WorldCalendar calendar = plan.calendar();
        CalendarInterval month = calendar.interval("1mo");
        test.assertTrue(calendar.at(0).day() == 31 && calendar.at(-1).day() == 30, "epoch offset");
        test.assertTrue(calendar.before("1y") == 365 * 20 && calendar.duration("1y") == 366 * 20, "directional year");
        test.assertTrue(month.at(0, -1) == -31 * 20 && month.next(-1) == 0, "negative boundaries");
        test.assertTrue(month.at(0, 1) == 29 * 20 && month.at(0, 2) == 60 * 20, "month-end drift");
        test.assertTrue(month.index(0, 60 * 20 - 1) == 1 && month.index(0, 60 * 20) == 2, "growth boundary");
        test.assertTrue(calendar.duration(29 * 20, "1mo") == 29 * 20, "relative month");
        CalendarInterval leap = calendar.interval("1y");
        test.assertTrue(calendar.at(leap.at(29 * 20, 1)).day() == 28 && calendar.at(leap.at(29 * 20, 4)).day() == 29, "leap day");
        for (long day : new long[]{-146098, -146097, -1, 0, 36524, 146097, 1000000000000L})
            test.assertTrue(calendar.system().day(calendar.system().date(day)) == day, "cycle round trip");
        Ledger ledger = new Ledger();
        ledger.bootstrap(plan, 42);
        test.assertTrue(ledger.serial() == 12 && ledger.time() == 0, "monthly prehistory");
        ledger.skip(29 * 20);
        ledger.tick(plan);
        test.assertTrue(ledger.serial() == 13 && ledger.calendar().at(ledger.time()).day() == 29, "February");
        ledger.fire(plan, Ledger.Origin.WORLD, "example:plan", null);
        Ledger resumed = new Ledger(ledger.snapshot());
        test.assertTrue(resumed.calendar().equals(calendar) && resumed.pending() == 1, "calendar snapshot");
        resumed.skip(29 * 20 - 1);
        resumed.tick(plan);
        test.assertTrue(resumed.pending() == 1 && resumed.serial() == 14, "early appointment");
        resumed.tick(plan);
        test.assertTrue(resumed.pending() == 0 && resumed.serial() == 15, "March 29 appointment");
        resumed.skip(2 * 20);
        resumed.tick(plan);
        test.assertTrue(resumed.serial() == 16 && resumed.time() == 60 * 20, "March 31 recurrence");
        Ledger normal = new Ledger();
        normal.bootstrap(plan, 42);
        for (int i = 0; i < 60 * 20; i++) {
            if (i == 29 * 20) normal.fire(plan, Ledger.Origin.WORLD, "example:plan", null);
            normal.tick(plan);
        }
        for (int i = 1; i <= 16; i++) test.assertTrue(normal.trace(i).equals(resumed.trace(i)), "calendar skip mismatch");
        test.succeed();
    }

    static void cycle(GameTestHelper test) {
        MinecraftServer server = test.getLevel().getServer();
        Program p = Program.load(server.registryAccess(), Identifier.parse("example:cycle"));
        Ledger l = new Ledger();
        l.bind("example:cycle", p);
        l.bootstrap(p, 42);
        CompoundTag before = l.snapshot();
        test.assertTrue(before.getCompound("calendar").isPresent(), "calendar must use structured NBT");
        test.assertTrue(before.keySet().stream().noneMatch(key -> key.startsWith("definition_")), "raw definition saved");
        EraReform<NamePool> reform = l.calendar().reform().orElseThrow();
        test.assertTrue(reform.minYears() == 3000 && reform.names() == p.calendar().reform().orElseThrow().names(), "shared reform pool");
        CompoundTag saved = before.getCompoundOrEmpty("calendar").getCompoundOrEmpty("reform");
        test.assertTrue(saved.getCompound("names").isPresent(), "snapshot must embed the name pool");
        List<WorldCalendar.Change> first = l.calendar().changes();
        test.assertTrue(
                first.size() >= 2 && l.calendar().at(0).eraYear() == 1201,
                "prehistory era missing");
        l.fire(p, Ledger.Origin.WORLD, "example:unify", null);
        test.assertTrue(l.calendar().changes().equals(first), "interval bypass");
        Ledger replay = new Ledger(before);
        test.assertTrue(replay.calendar().reform().orElseThrow().equals(reform), "reform snapshot drift");
        Ledger other = new Ledger();
        other.bootstrap(p, 43);
        test.assertTrue(
                !other.calendar()
                        .changes()
                        .getFirst()
                        .era()
                        .name()
                        .equals(first.getFirst().era().name()),
                "seed-independent name");
        for (Ledger ledger : List.of(l, replay)) {
            ledger.skip(p.calendar().duration("1800y"));
            for (int i = 0; i < 20 && ledger.skipping(); i++) ledger.tick(p);
            test.assertTrue(!ledger.skipping(), "threshold skip stalled");
            ledger.fire(p, Ledger.Origin.WORLD, "example:unify", null);
            test.assertTrue(
                    ledger.calendar().changes().size() == first.size() + 1
                            && ledger.calendar().at(ledger.time()).eraYear() == 1,
                    "exact threshold");
            ledger.skip(p.calendar().duration("30000y"));
            for (int i = 0; i < 100 && ledger.skipping(); i++) ledger.tick(p);
            test.assertTrue(!ledger.skipping(), "skip did not finish");
        }
        List<WorldCalendar.Change> changes = l.calendar().changes();
        test.assertTrue(
                changes.size() > first.size() + 1
                        && changes.stream()
                                .map(WorldCalendar.Change::era)
                                .toList()
                                .equals(
                                        replay.calendar().changes().stream()
                                                .map(WorldCalendar.Change::era)
                                                .toList()),
                "name drift");
        test.assertTrue(
                changes.stream().map(c -> c.era().name()).distinct().count() == changes.size(),
                "repeated name");
        test.assertTrue(
                new Ledger(l.snapshot()).calendar().equals(l.calendar())
                        && new Ledger(before).calendar().changes().equals(first),
                "rollback drift");
        try {
            Path file =
                    GraphExport.write(
                            l.snapshot(),
                            "Cycle",
                            server.getServerDirectory().resolve("cycle-graphs"));
            JsonArray nodes =
                    JsonParser.parseString(Files.readString(file))
                            .getAsJsonObject()
                            .getAsJsonArray("nodes");
            test.assertTrue(
                    !nodes.get(0)
                            .getAsJsonObject()
                            .get("date")
                            .equals(nodes.get(1).getAsJsonObject().get("date")),
                    "same-tick date rewritten");
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        test.succeed();
    }

    static void eras(GameTestHelper test) {
        MinecraftServer server = test.getLevel().getServer();
        Program plan = Program.load(server.registryAccess(), Identifier.parse("example:eras"));
        WorldCalendar c = plan.calendar();
        long change = c.duration("2y");
        test.assertTrue(
                c.at(-c.duration("100y") - 1).era() == null
                        && c.at(-c.duration("100y")).eraYear() == 1,
                "first era");
        test.assertTrue(
                c.at(0).year() == 0
                        && c.at(0).eraYear() == 51
                        && c.at(change - 1).eraYear() == 52
                        && c.at(change).eraYear() == 1,
                "era boundary");
        Ledger ledger = new Ledger();
        ledger.bootstrap(plan, 42);
        ledger.skip(change + c.duration("3d"));
        for (int i = 0; i < 64 && ledger.skipping(); i++) ledger.tick(plan);
        Ledger restored = new Ledger(ledger.snapshot());
        test.assertTrue(
                restored.calendar().at(restored.time()).toString().equals("昭明元年1月4日")
                        && restored.serial() == 30
                        && restored.pending() == 0,
                "era restore/timer drift");
        try {
            Path file =
                    GraphExport.write(
                            restored.snapshot(),
                            "Three Eras",
                            server.getServerDirectory().resolve("era-graphs"));
            JsonArray nodes =
                    JsonParser.parseString(Files.readString(file))
                            .getAsJsonObject()
                            .getAsJsonArray("nodes");
            test.assertTrue(
                    nodes.get(0).getAsJsonObject().get("date").getAsString().equals("太初元年1月1日"),
                    "era history");
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        test.succeed();
    }

    static void calendar(GameTestHelper test) {
        MinecraftServer server = test.getLevel().getServer();
        Program p = Program.load(server.registryAccess(), Identifier.parse("example:retreat"));
        WorldCalendar c = p.calendar();
        test.assertTrue(
                c.at(-1).year() == -1
                        && c.at(-1).month() == 12
                        && c.at(-1).day() == 30
                        && c.at(-1).tickOfDay() == 19,
                "negative calendar boundary");
        test.assertTrue(
                c.at(-c.duration("100y")).year() == -100
                        && WorldCalendar.DEFAULT.duration("300y") == 2592000000L,
                "long duration");
        Ledger original = new Ledger();
        original.bootstrap(p, 42);
        Ledger normal = new Ledger(original.snapshot());
        normal.tick(p);
        test.assertTrue(normal.time() == 1, "fractional rate");
        normal = new Ledger(normal.snapshot());
        normal.tick(p);
        test.assertTrue(normal.time() == 3, "fraction lost on restore");
        long goal = c.duration("1y") + c.duration("3d");
        for (int i = 0; i < goal && normal.time() < goal; i++) normal.tick(p);
        test.assertTrue(normal.time() == goal && normal.serial() == 15, "baseline clock drift");
        original.skip(goal);
        for (int i = 0; i < 32 && original.skipping(); i++) original.tick(p);
        test.assertTrue(
                original.time() == goal && original.serial() == 15 && original.pending() == 0,
                "monthly/annual/timer order");
        for (int i = 1; i <= 15; i++)
            test.assertTrue(normal.trace(i).equals(original.trace(i)), "skip differs at " + i);
        try {
            Path file =
                    GraphExport.write(
                            original.snapshot(),
                            "Retreat",
                            server.getServerDirectory().resolve("retreat-graphs"));
            JsonArray nodes =
                    JsonParser.parseString(Files.readString(file))
                            .getAsJsonObject()
                            .getAsJsonArray("nodes");
            test.assertTrue(
                    nodes.get(0).getAsJsonObject().get("date").getAsString().equals("初始900年1月1日")
                            && nodes.get(14)
                                    .getAsJsonObject()
                                    .get("date")
                                    .getAsString()
                                    .equals("初始1001年1月4日"),
                    "calendar export drift");
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        original.skip(c.duration("100y"));
        original.tick(p);
        Ledger resumed = new Ledger(original.snapshot());
        test.assertTrue(
                resumed.skipping() && resumed.target() == goal + c.duration("100y"),
                "lost skip target");
        test.assertTrue(
                original.cancelSkip() && !original.skipping() && original.time() < resumed.target(),
                "cancel failed");
        for (int i = 0; i < 2000 && resumed.skipping(); i++) resumed.tick(p);
        test.assertTrue(
                resumed.time() == goal + c.duration("100y")
                        && resumed.serial() == 1415
                        && resumed.pending() == 0,
                "century skip drift");
        test.succeed();
    }
}
