package com.iafenvoy.causalitytest.probe;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iafenvoy.causality.RuleApi;
import com.iafenvoy.causality.data.EventDefinition;
import com.iafenvoy.causality.registry.CausalityRegistries;
import com.iafenvoy.causality.runtime.Program;
import com.mojang.serialization.JsonOps;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;

import java.util.Map;

final class RuleTests {
    private static JsonObject event(String rules) {
        return JsonParser.parseString("{\"scope\":{\"kind\":\"world\"},\"facts\":{\"n\":0},\"rules\":" + rules + "}").getAsJsonObject();
    }

    static void unified(GameTestHelper h) {
        var profile = TestProgram.profile(h.getLevel().getServer().registryAccess());
        profile.getAsJsonArray("entries").add("fixture:rules");
        var event = event("""
                [{"id":"start","on":"fixture:start","when":{"type":"causality:all","value":[
                  {"type":"causality:fact","value":["n",0]},
                  {"type":"fixture:zero"}]},"then":[
                  {"type":"causality:add","value":["n",2]},
                  {"type":"fixture:add","delta":3},
                  {"type":"causality:emit","value":"fixture:done"}]},
                 {"id":"finish","on":"fixture:done","then":[{"type":"causality:add","value":["n",1]}]}]
                """);
        Program plan = TestProgram.compile(profile, event);
        var result = plan.evaluate(Map.of("world|fixture:rules#n", 0), "fixture:start");
        h.assertTrue(result.facts().get("world|fixture:rules#n").equals(6), "mixed built-in and extension execution");
        var ops = h.getLevel().getServer().registryAccess().createSerializationContext(JsonOps.INSTANCE);
        var decoded = EventDefinition.CODEC.parse(ops, event).getOrThrow();
        var encoded = EventDefinition.CODEC.encodeStart(ops, decoded).getOrThrow();
        h.assertTrue(encoded.equals(event), "typed rules did not round trip");
        h.assertTrue(RuleApi.NODE_CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("{\"set\":[\"n\",1]}")).isError(), "legacy rule accepted");
        h.assertTrue(CausalityRegistries.CONDITION_TYPE.containsKey(Identifier.parse("causality:all")), "missing built-in condition");
        h.assertTrue(CausalityRegistries.EFFECT_TYPE.containsKey(Identifier.parse("causality:spawn")), "missing object effect");
        h.assertTrue(CausalityRegistries.SELECTOR_TYPE.containsKey(Identifier.parse("causality:pair")), "missing built-in selector");
        h.assertTrue(plan.version().equals(TestProgram.compile(profile, event).version()), "unstable version");
        h.succeed();
    }

    static void references(GameTestHelper h) {
        var profile = TestProgram.profile(h.getLevel().getServer().registryAccess());
        profile.getAsJsonArray("entries").add("fixture:rules");
        var event = event("""
                [{"id":"broken","on":"fixture:start","when":{"type":"causality:all","value":[
                   {"type":"causality:fact","value":["missing_a",0]},
                   {"type":"causality:not","value":{"type":"causality:fact","value":["missing_b",0]}},
                   {"type":"causality:capacity","value":"fixture:missing_type"},
                   {"type":"causality:stat","value":["missing_stat","eq",0]}]},"then":[
                   {"type":"causality:emit","value":"fixture:missing_emit"},
                   {"type":"causality:schedule","value":["job","1t","fixture:missing_timer"]},
                   {"type":"causality:instance","series":"fixture:series","action":"open","delay":"1t","on_due":"fixture:missing_due"},
                   {"type":"causality:event_name","value":{"pool":"fixture:missing_pool"}},
                   {"type":"causality:set","value":["missing_c",0]}]}]
                """);
        try {
            TestProgram.compile(profile, event);
            throw new AssertionError("Accepted dangling references");
        } catch (IllegalArgumentException expected) {
            String message = expected.getMessage();
            for (String fragment : new String[]{"fixture:rules#broken", "when.value[0]", "when.value[1].value",
                    "missing_a", "missing_b", "missing_type", "stat requires object scope", "missing_emit",
                    "missing_timer", "then[2].on_due", "missing_due", "missing_pool", "missing_c"})
                h.assertTrue(message.contains(fragment), "Missing reference diagnostic: " + fragment + " in " + message);
        }
        h.succeed();
    }
}
