package com.iafenvoy.causalitytest.probe;

import com.google.gson.JsonParser;
import com.iafenvoy.causality.RuleApi;
import com.iafenvoy.causality.registry.CausalityResourceKeys;
import com.iafenvoy.causality.runtime.*;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.util.*;

public final class WorldTests {
    public static void register(RegisterEvent e) {
        e.register(CausalityResourceKeys.CONDITION_TYPE, r -> r.register(Identifier.parse("fixture:zero"),
                MapCodec.unit((RuleApi.Condition) c -> !(c instanceof RuleApi.Write) && c.fact("n").equals(0))));
        e.register(CausalityResourceKeys.EFFECT_TYPE, r -> r.register(Identifier.parse("fixture:add"),
                Codec.INT.fieldOf("delta").xmap(Add::new, Add::delta)));
    }
    record Add(int delta) implements RuleApi.Effect {
        public void apply(RuleApi.Write c) { c.set("n", Math.addExact((int)c.fact("n"), this.delta)); }
    }
    static void extensions(GameTestHelper h) {
        var json = TestProgram.profile(h.getLevel().getServer().registryAccess());
        json.getAsJsonArray("entries").add("fixture:event");
        String raw = """
                {"scope":{"kind":"world"},"facts":{"n":0},"rules":[
                {"id":"once","on":"fixture:add","when":{"type":"fixture:zero"},"then":[{"type":"fixture:add","delta":7}]},
                {"id":"bad","on":"fixture:bad","then":[{"type":"fixture:add","delta":1},{"type":"fixture:add","delta":2147483647}]}]}
                """;
        var p = TestProgram.compile(json, JsonParser.parseString(raw).getAsJsonObject());
        var l = new Ledger();
        l.fire(p, Ledger.Origin.WORLD, "fixture:add", null);
        l.fire(p, Ledger.Origin.WORLD, "fixture:add", null);
        var before = l.snapshot();
        h.assertTrue(l.serial() == 1 && l.trace(1).contains("7"), "plugin condition/effect");
        try { l.fire(p, Ledger.Origin.WORLD, "fixture:bad", null); h.fail("expected overflow"); }
        catch (ArithmeticException expected) { h.assertTrue(before.equals(l.snapshot()), "extension leaked writes"); }
        try { TestProgram.compile(json, JsonParser.parseString(raw.replace("fixture:zero", "fixture:missing")).getAsJsonObject()); h.fail("unknown operation"); }
        catch (IllegalArgumentException expected) { h.assertTrue(expected.getMessage().contains("fixture:event#once"), "missing rule id"); }
        h.succeed();
    }
    static Program plan(GameTestHelper h) {
        return Program.load(h.getLevel().getServer().registryAccess(), Identifier.parse("example:assembly"));
    }
    static void fire(Ledger l, Program p, String signal) { l.fire(p, Ledger.Origin.WORLD, "example:" + signal, null); }
    static void assembly(GameTestHelper h) {
        var p = plan(h);
        var l = new Ledger();
        l.bootstrap(p, 88);
        fire(l,p,"setup"); fire(l,p,"check");
        h.assertTrue(l.serial() == 2 && l.causes(2).contains(1L), "cross-type source");
        fire(l,p,"open");
        l.tick(p);
        fire(l,p,"delay"); fire(l,p,"begin");
        var before = l.snapshot();
        try { fire(l,p,"fail"); h.fail("invalid transition"); }
        catch (IllegalStateException expected) { h.assertTrue(l.snapshot().equals(before), "failed chain leaked"); }
        l = new Ledger(before);
        for (int i=0;i<5;i++) l.tick(p);
        h.assertTrue(l.time()==6 && l.instances().getFirst().stage().equals("running"), "original timer leaked");
        l.tick(p); fire(l,p,"claim");
        var claimed = l.snapshot();
        l = new Ledger(claimed); fire(l,p,"claim");
        h.assertTrue(l.instances().getFirst().claimed() && l.snapshot().equals(claimed), "double claim");
        fire(l,p,"open"); fire(l,p,"cancel"); fire(l,p,"open"); fire(l,p,"retire");
        h.assertTrue(l.instances().size()==3 && l.instances().stream().filter(e -> e.stage().equals("cancelled")).count()==2 && l.pending()==0, "host cancellation");
        var restored = new Ledger(l.snapshot());
        h.assertTrue(restored.relations("2",2).size()==2 && restored.relations("2",3).size()==1 && restored.relations("2",7).isEmpty(), "historical bounds");
        h.assertTrue(restored.relationHistory("1").stream().anyMatch(r -> r.closedBy()==restored.serial() && r.strength()==75 && !r.mutual()), "closing source");
        h.succeed();
    }
    static void tiers(GameTestHelper h) {
        var p = plan(h);
        List<Ledger.Origin> origins = new ArrayList<>();
        for(int i=0;i<4;i++) origins.add(new Ledger.Origin(null,"","minecraft:overworld",i,0));
        Ledger a = new Ledger(), b = new Ledger();
        try (Frames frames = new Frames()) {
            for (var l : List.of(a,b)) {
                frames.submit(l,p,l==a?origins:origins.reversed());
                h.assertTrue(frames.commit(l,p) && l.pending()==5,"cell dedup");
                l.tick(p);
                h.assertTrue(l.time()==0 && l.pending()>=3,"tier quota");
            }
            b = new Ledger(b.snapshot());
            for (var l : List.of(a,b)) {
                for(int i=0;i<12 && l.pending()>0;i++) l.tick(p);
                l.tick(p);
                frames.submit(l,p,origins);
                h.assertTrue(frames.commit(l,p) && l.pending()==4,"independent period");
            }
            h.assertTrue(a.snapshot().equals(b.snapshot()),"tier order/restore");
        }
        h.succeed();
    }
    static void parallel(GameTestHelper h) {
        Program slow = plan(h), fast = Program.load(h.getLevel().getServer().registryAccess(), Identifier.parse("example:throughput"));
        var origins = new ArrayList<Ledger.Origin>();
        for (int x = 0; x < 4; x++) origins.add(new Ledger.Origin(null, "", "minecraft:overworld", x, 0));
        var repeated = Collections.nCopies(32, origins.reversed()).stream().flatMap(Collection::stream).toList();
        Ledger serial = new Ledger(), parallel = new Ledger();
        try (Frames frames = new Frames()) {
            frames.submit(serial, slow, origins);
            h.assertTrue(frames.commit(serial, slow), "small batch must run synchronously");
            drain(h, serial, slow);
            frames.submit(parallel, fast, repeated);
            long deadline = System.nanoTime() + 2_000_000_000L;
            while (!frames.commit(parallel, fast)) {
                if (System.nanoTime() > deadline) throw new IllegalStateException("Grid workers timed out");
                Thread.yield();
            }
            drain(h, parallel, fast);
            h.assertTrue(serial.snapshot().equals(parallel.snapshot()), "worker partition or quota changed the outcome");
            var restored = new Ledger(serial.snapshot());
            frames.submit(parallel, fast, repeated);
            h.assertTrue(frames.commit(restored, slow) && restored.snapshot().equals(serial.snapshot()), "future frame leaked into restored branch");
        }
        h.succeed();
    }
    private static void drain(GameTestHelper h, Ledger ledger, Program plan) {
        for (int i = 0; i < 12 && ledger.pending() > 0; i++) ledger.tick(plan);
        h.assertTrue(ledger.pending() == 0 && ledger.time() == 1, "dispatch did not converge");
    }
    static void regional(GameTestHelper h) {
        var p=plan(h); var l=new Ledger(); l.bootstrap(p,123);
        for(int i=0;i<3;i++) l.tick(p);
        fire(l,p,"setup");
        for(int i=0;i<4;i++) l.tick(p);
        long n=l.serial(); var other=new Ledger(l.snapshot());
        l.discover(p,"west"); l.discover(p,"east"); other.discover(p,"east"); other.discover(p,"west");
        var history=l.regionalHistory("west").orElseThrow();
        h.assertTrue(history.entries().size()==3 && history.entries().getFirst().cause()==0 && history.entries().getLast().cause()==n, "milestone boundary");
        h.assertTrue(l.serial()==n && other.snapshot().equals(l.snapshot()), "retroactive journal write");
        var loaded=new Ledger(l.snapshot()); loaded.tick(p); loaded.discover(p,"west");
        h.assertTrue(loaded.regionalHistory("west").orElseThrow().equals(history),"recompiled region");
        h.succeed();
    }
}
