package com.iafenvoy.causalitytest.probe;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.runtime.engine.Ledger;
import com.iafenvoy.causality.runtime.engine.Program;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;

final class UpgradeTests {
    private static Program plan(GameTestHelper h, int delta) {
        JsonObject profile = TestProgram.profile(h.getLevel().getServer().registryAccess());
        profile.getAsJsonArray("entries").add("fixture:upgrade");
        return TestProgram.compile(profile, JsonParser.parseString("""
                {"scope":{"kind":"world"},"facts":{"n":2147483647},"rules":[
                  {"id":"open","on":"fixture:open","then":[{"type":"causality:schedule","key":"job","delay":"1t","signal":"fixture:due"}]},
                  {"id":"done","on":"fixture:due","then":[{"type":"causality:add","fact":"n","amount":%d}]}]}
                """.formatted(delta)).getAsJsonObject());
    }
    static void compatibility(GameTestHelper h) {
        Program empty = Program.load(h.getLevel().getServer().registryAccess(), Identifier.fromNamespaceAndPath(Causality.MOD_ID, "default"));
        Program p = plan(h, -1);
        Ledger ledger = new Ledger();
        ledger.bind("fixture:upgrade", p);
        ledger.fire(p, Ledger.Origin.WORLD, "fixture:open", null);
        String sealed = ledger.trace(1);
        ledger = new Ledger(ledger.snapshot());
        Program changed = plan(h, -2);
        ledger.bind("fixture:upgrade", changed);
        ledger.tick(changed);
        h.assertTrue(ledger.trace(1).equals(sealed) && ledger.serial() == 2 && ledger.trace(2).contains("2147483645"), "upgrade lost old history or future rule");
        CompoundTag before = ledger.snapshot();
        try { ledger.bind("fixture:upgrade", empty); h.fail("removed schema accepted"); }
        catch (IllegalStateException expected) { h.assertTrue(ledger.snapshot().equals(before), "failed upgrade mutated history"); }
        h.succeed();
    }
    static void recovery(GameTestHelper h) {
        Program p = plan(h, 1);
        Ledger ledger = new Ledger();
        ledger.fire(p, Ledger.Origin.WORLD, "fixture:open", null);
        ledger.tick(p);
        h.assertTrue(ledger.failures() == 1 && ledger.pending() == 0 && ledger.serial() == 1, "failed timer leaked changes");
        ledger = new Ledger(ledger.snapshot());
        h.assertTrue(!ledger.resolveFailure(p, 1, true) && ledger.inspectFailure(1).contains("retries=1"), "lost retry");
        Ledger other = new Ledger(ledger.snapshot());
        other.fire(p, Ledger.Origin.WORLD, "fixture:open", null);
        h.assertTrue(!other.resolveFailure(p, 1, true) && other.resolveFailure(p, 1, false) && other.pending() == 1, "stale replay");
        h.assertTrue(ledger.resolveFailure(plan(h,-1), 1, true) && ledger.failures() == 0 && ledger.serial() == 2 && ledger.causes(2).contains(1L), "retry failed");
        h.assertTrue(!ledger.resolveFailure(p, 1, true), "duplicate retry");
        JsonObject profile = TestProgram.profile(h.getLevel().getServer().registryAccess());
        profile.getAsJsonArray("entries").add("fixture:guard");
        Program guard = TestProgram.compile(profile, JsonParser.parseString("""
                {"scope":{"kind":"world"},"facts":{"ok":false},"rules":[
                  {"id":"start","on":"fixture:start","then":[{"type":"causality:instance","series":"fixture:test","action":"open","delay":"1t","on_due":"fixture:end"}]},
                  {"id":"end","on":"fixture:end","when":{"type":"causality:fact","fact":"ok","value":true},"then":[{"type":"causality:instance","series":"fixture:test","action":"finish"}]}]}
                """).getAsJsonObject());
        Ledger guarded = new Ledger();
        guarded.fire(guard, Ledger.Origin.WORLD, "fixture:start", null);
        guarded.tick(guard);
        h.assertTrue(guarded.failures() == 1 && guarded.serial() == 1, "silently lost instance deadline");
        h.succeed();
    }
}
