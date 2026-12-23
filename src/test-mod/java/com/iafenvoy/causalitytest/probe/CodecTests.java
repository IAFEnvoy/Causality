package com.iafenvoy.causalitytest.probe;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iafenvoy.causality.data.DefinitionFields;
import com.iafenvoy.causality.data.ProfileDefinition;
import com.iafenvoy.causality.data.Simulation;
import com.iafenvoy.causality.data.SimulationDefinition;
import com.iafenvoy.causality.runtime.Program;
import java.util.UUID;
import com.iafenvoy.causality.registry.CausalityResourceKeys;
import com.iafenvoy.causality.runtime.Ledger;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.*;

class CodecTests {
    static void holders(GameTestHelper h) {
        var lookup = h.getLevel().getServer().registryAccess();
        var ops = lookup.createSerializationContext(JsonOps.INSTANCE);
        var json = TestProgram.profile(lookup);
        var entries = json.getAsJsonArray("entries");
        var id = Identifier.parse("example:first_visit");
        entries.add(id.toString());
        var profile = ProfileDefinition.CODEC.parse(ops, json).getOrThrow();
        var holder = profile.entries().getFirst();
        h.assertTrue(holder.is(id) && holder.isBound(), "event holder not bound");
        h.assertTrue(holder.value() == lookup.lookupOrThrow(CausalityResourceKeys.EVENT).getOrThrow(ResourceKey.create(CausalityResourceKeys.EVENT, id)).value(), "event copied");
        h.assertTrue(ProfileDefinition.CODEC.encodeStart(ops, profile).getOrThrow().equals(json), "reference did not round trip");
        entries.add("example:missing_event");
        h.assertTrue(ProfileDefinition.CODEC.parse(ops, json).isError(), "unknown event accepted");
        h.succeed();
    }

    static void strategies(GameTestHelper h) {
        var lookup = h.getLevel().getServer().registryAccess();
        var ops = lookup.createSerializationContext(JsonOps.INSTANCE);
        var json = new JsonObject();
        for (String invalid : new String[]{"null", "{}", "[]", "1.25", "2147483648", "-2147483649"}) {
            try {
                DefinitionFields.scalar(JsonParser.parseString(invalid));
                h.fail("Accepted invalid scalar: " + invalid);
            } catch (IllegalArgumentException expected) {
                h.assertTrue(expected.getMessage().startsWith("Expected"), "Missing scalar diagnostic");
            }
        }
        var defaults = ProfileDefinition.CODEC.parse(ops, json).getOrThrow();
        h.assertTrue(defaults.entries().isEmpty() && !defaults.history().enabled(), "empty profile");
        h.assertTrue(defaults.identity().enabled() && defaults.identity().maxCodepoints() == 16, "default identity");
        var identity = new JsonObject();
        json.add("identity", identity);
        identity.addProperty("fallback", "causality:anonymous");
        var profile = ProfileDefinition.CODEC.parse(ops, json).getOrThrow();
        var plan = Program.compile(profile, lookup);
        var ledger = new Ledger();
        var id = new UUID(0, 42);
        h.assertTrue(ledger.credit(plan, id, "Alex").equals("佚名"), "anonymous credit");
        ledger.rename(id, "江月");
        h.assertTrue(ledger.credit(plan, id, "Alex").equals("江月"), "explicit credit");
        ledger.rename(id, "");
        h.assertTrue(ledger.credit(plan, id, "Alex").equals("佚名"), "reset credit");
        identity.addProperty("fallback", "example:missing");
        h.assertTrue(ProfileDefinition.CODEC.parse(ops, json).isError(), "unknown fallback accepted");

        var input = new JsonObject();
        var codec = SimulationDefinition.CODEC;
        h.assertTrue(codec.parse(ops, input).getOrThrow().resolve().equals(Simulation.DEFAULT), "simulation defaults");
        input.addProperty("provider", "causality:whole_dimension");
        var definition = codec.parse(ops, input).getOrThrow();
        h.assertTrue(codec.encodeStart(ops, definition).getOrThrow().equals(input), "provider round trip");
        var provider = definition.resolve().provider();
        var region = provider.locate("a", -100, 0, 32, null);
        h.assertTrue(region.equals(provider.locate("a", 100, 50, 32, null)), "dimension split");
        h.assertTrue(!region.equals(provider.locate("b", -100, 0, 32, null)), "dimensions merged");
        input.addProperty("provider", "example:missing");
        h.assertTrue(codec.parse(ops, input).isError(), "unknown provider accepted");
        h.succeed();
    }

    static void run(GameTestHelper h) {
        try {
            var tag =
                    TagParser.parseCompoundFully(
                            """
                            {clock:45L,serial:2L,jobs:{one:{due:49L,parent:2L,signal:'test',actor:'00000000-0000-0000-0000-000000000001',dimension:'minecraft:overworld',x:3,z:-2}},frame:{'0':{dimension:'minecraft:overworld',x:3,z:-2}},legacy:[B;1b,2b]}
                            """);
            var ledger = new Ledger(tag);
            var snapshot = ledger.snapshot();
            if (ledger.time() != 45
                    || ledger.serial() != 2
                    || ledger.pending() != 1
                    || !snapshot.equals(new Ledger(snapshot).snapshot())
                    || !snapshot.get("legacy").equals(tag.get("legacy")))
                throw new AssertionError("v1 round trip");
            snapshot.remove("legacy");
            if (!ledger.snapshot().contains("legacy")) throw new AssertionError("shared snapshot");
            tag.getCompoundOrEmpty("jobs").getCompoundOrEmpty("one").remove("due");
            if (Ledger.CODEC.parse(NbtOps.INSTANCE, tag).isSuccess())
                throw new AssertionError("missing due accepted");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        var bad = new JsonObject();
        bad.addProperty("sample_ticks", 1.5);
        h.assertTrue(SimulationDefinition.CODEC.parse(JsonOps.INSTANCE, bad).isError(), "fractional ticks accepted");
        h.succeed();
    }
}
