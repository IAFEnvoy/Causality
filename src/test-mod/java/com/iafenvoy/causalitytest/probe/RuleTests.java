package com.iafenvoy.causalitytest.probe;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.api.RuleApi;
import com.iafenvoy.causality.data.event.EventDefinition;
import com.iafenvoy.causality.registry.CausalityRegistries;
import com.iafenvoy.causality.runtime.engine.Program;
import com.mojang.serialization.JsonOps;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;

import java.util.Map;

final class RuleTests {
    private static JsonObject event(String rules) {
        return JsonParser.parseString("{\"scope\":{\"kind\":\"world\"},\"facts\":{\"n\":0},\"rules\":" + rules + "}").getAsJsonObject();
    }

    static void unified(GameTestHelper h) {
        JsonObject profile = TestProgram.profile(h.getLevel().getServer().registryAccess());
        profile.getAsJsonArray("entries").add("fixture:rules");
        JsonObject event = event("""
                [{"id":"start","on":"fixture:start","when":{"type":"causality:all","value":[
                  {"type":"causality:fact","fact":"n","value":0},
                  {"type":"fixture:zero"}]},"then":[
                  {"type":"causality:add","fact":"n","amount":2},
                  {"type":"fixture:add","delta":3},
                  {"type":"causality:emit","signal":"fixture:done"}]},
                 {"id":"finish","on":"fixture:done","then":[{"type":"causality:add","fact":"n","amount":1}]}]
                """);
        Program plan = TestProgram.compile(profile, event);
        Program.Result result = plan.evaluate(Map.of("world|fixture:rules#n", 0), "fixture:start");
        h.assertTrue(result.facts().get("world|fixture:rules#n").equals(6), "mixed built-in and extension execution");
        RegistryOps<JsonElement> ops = h.getLevel().getServer().registryAccess().createSerializationContext(JsonOps.INSTANCE);
        EventDefinition decoded = EventDefinition.CODEC.parse(ops, event).getOrThrow();
        JsonElement encoded = EventDefinition.CODEC.encodeStart(ops, decoded).getOrThrow();
        h.assertTrue(encoded.equals(event), "typed rules did not round trip");
        h.assertTrue(RuleApi.Effect.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("{\"set\":[\"n\",1]}")).isError(), "legacy rule accepted");
        h.assertTrue(CausalityRegistries.CONDITION_TYPE.containsKey(Identifier.fromNamespaceAndPath(Causality.MOD_ID, "all")), "missing built-in condition");
        h.assertTrue(CausalityRegistries.EFFECT_TYPE.containsKey(Identifier.fromNamespaceAndPath(Causality.MOD_ID, "spawn")), "missing object effect");
        h.assertTrue(CausalityRegistries.SELECTOR_TYPE.containsKey(Identifier.fromNamespaceAndPath(Causality.MOD_ID, "pair")), "missing built-in selector");
        h.assertTrue(plan.version().equals(TestProgram.compile(profile, event).version()), "unstable version");
        h.succeed();
    }

    static void references(GameTestHelper h) {
        JsonObject profile = TestProgram.profile(h.getLevel().getServer().registryAccess());
        profile.getAsJsonArray("entries").add("fixture:rules");
        JsonObject event = event("""
                [{"id":"broken","on":"fixture:start","when":{"type":"causality:all","value":[
                   {"type":"causality:fact","fact":"missing_a","value":0},
                   {"type":"causality:not","value":{"type":"causality:fact","fact":"missing_b","value":0}},
                   {"type":"causality:capacity","object_type":"fixture:missing_type"},
                   {"type":"causality:stat","stat":"missing_stat","comparison":"eq","amount":0}]},"then":[
                   {"type":"causality:emit","signal":"fixture:missing_emit"},
                   {"type":"causality:schedule","key":"job","delay":"1t","signal":"fixture:missing_timer"},
                   {"type":"causality:instance","series":"fixture:series","action":"open","delay":"1t","on_due":"fixture:missing_due"},
                   {"type":"causality:event_name","value":{"pool":"fixture:missing_pool"}},
                   {"type":"causality:set","fact":"missing_c","value":0}]}]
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
