package com.iafenvoy.causalitytest.probe;

import com.google.gson.JsonParser;
import com.iafenvoy.causality.runtime.Ledger;
import com.iafenvoy.causality.runtime.Program;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;

final class UpgradeTests {
    private static Program plan(GameTestHelper h, int delta) {
        var profile = TestProgram.profile(h.getLevel().getServer().registryAccess());
        profile.getAsJsonArray("entries").add("fixture:upgrade");
        return TestProgram.compile(profile, JsonParser.parseString("""
                {"scope":{"kind":"world"},"facts":{"n":2147483647},"rules":[
                  {"id":"open","on":"fixture:open","then":[{"type":"causality:schedule","value":["job","1t","fixture:due"]}]},
                  {"id":"done","on":"fixture:due","then":[{"type":"causality:add","value":["n",%d]}]}]}
                """.formatted(delta)).getAsJsonObject());
    }
    static void compatibility(GameTestHelper h) {
        var old = new Ledger();
        old.bind("causality:default", "20387e1d803440cfad6c0d9e258c74c5591aa3e76e0a928da4af84e76b7162a4");
        var empty = Program.load(h.getLevel().getServer().registryAccess(), Identifier.parse("causality:default"));
        old.bind("causality:default", empty);
        var p = plan(h, -1);
        var ledger = new Ledger();
        ledger.bind("fixture:upgrade", p);
        ledger.fire(p, Ledger.Origin.WORLD, "fixture:open", null);
        String sealed = ledger.trace(1);
        ledger = new Ledger(ledger.snapshot());
        var changed = plan(h, -2);
        ledger.bind("fixture:upgrade", changed);
        ledger.tick(changed);
        h.assertTrue(ledger.trace(1).equals(sealed) && ledger.serial() == 2 && ledger.trace(2).contains("2147483645"), "upgrade lost old history or future rule");
        var before = ledger.snapshot();
        try { ledger.bind("fixture:upgrade", empty); h.fail("removed schema accepted"); }
        catch (IllegalStateException expected) { h.assertTrue(ledger.snapshot().equals(before), "failed upgrade mutated history"); }
        h.succeed();
    }
    static void recovery(GameTestHelper h) {
        var p = plan(h, 1);
        var ledger = new Ledger();
        ledger.fire(p, Ledger.Origin.WORLD, "fixture:open", null);
        ledger.tick(p);
        h.assertTrue(ledger.failures() == 1 && ledger.pending() == 0 && ledger.serial() == 1, "failed timer leaked changes");
        ledger = new Ledger(ledger.snapshot());
        h.assertTrue(!ledger.resolveFailure(p, 1, true) && ledger.inspectFailure(1).contains("retries=1"), "lost retry");
        var other = new Ledger(ledger.snapshot());
        other.fire(p, Ledger.Origin.WORLD, "fixture:open", null);
        h.assertTrue(!other.resolveFailure(p, 1, true) && other.resolveFailure(p, 1, false) && other.pending() == 1, "stale replay");
        h.assertTrue(ledger.resolveFailure(plan(h,-1), 1, true) && ledger.failures() == 0 && ledger.serial() == 2 && ledger.causes(2).contains(1L), "retry failed");
        h.assertTrue(!ledger.resolveFailure(p, 1, true), "duplicate retry");
        var profile = TestProgram.profile(h.getLevel().getServer().registryAccess());
        profile.getAsJsonArray("entries").add("fixture:guard");
        var guard = TestProgram.compile(profile, JsonParser.parseString("""
                {"scope":{"kind":"world"},"facts":{"ok":false},"rules":[
                  {"id":"start","on":"fixture:start","then":[{"type":"causality:instance","series":"fixture:test","action":"open","delay":"1t","on_due":"fixture:end"}]},
                  {"id":"end","on":"fixture:end","when":{"type":"causality:fact","value":["ok",true]},"then":[{"type":"causality:instance","series":"fixture:test","action":"finish"}]}]}
                """).getAsJsonObject());
        var guarded = new Ledger();
        guarded.fire(guard, Ledger.Origin.WORLD, "fixture:start", null);
        guarded.tick(guard);
        h.assertTrue(guarded.failures() == 1 && guarded.serial() == 1, "silently lost instance deadline");
        h.succeed();
    }
}
