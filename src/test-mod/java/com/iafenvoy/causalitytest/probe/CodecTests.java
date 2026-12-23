package com.iafenvoy.causalitytest.probe;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iafenvoy.causality.api.RuleApi;
import com.iafenvoy.causality.data.event.EventDefinition;
import com.iafenvoy.causality.data.event.FactValue;
import com.iafenvoy.causality.data.ProfileDefinition;
import com.iafenvoy.causality.data.simulation.RegionProvider;
import com.iafenvoy.causality.data.simulation.Simulation;
import com.iafenvoy.causality.data.simulation.SimulationDefinition;
import com.iafenvoy.causality.registry.CausalityResourceKeys;
import com.iafenvoy.causality.runtime.engine.Ledger;
import com.iafenvoy.causality.runtime.engine.Program;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.*;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;

import java.util.List;
import java.util.UUID;

class CodecTests {
    static void holders(GameTestHelper h) {
        RegistryAccess.Frozen lookup = h.getLevel().getServer().registryAccess();
        RegistryOps<JsonElement> ops = lookup.createSerializationContext(JsonOps.INSTANCE);
        JsonObject json = TestProgram.profile(lookup);
        JsonArray entries = json.getAsJsonArray("entries");
        Identifier id = Identifier.parse("example:first_visit");
        entries.add(id.toString());
        ProfileDefinition profile = ProfileDefinition.CODEC.parse(ops, json).getOrThrow();
        Holder<EventDefinition> holder = profile.entries().getFirst();
        h.assertTrue(holder.is(id) && holder.isBound(), "event holder not bound");
        h.assertTrue(holder.value() == lookup.lookupOrThrow(CausalityResourceKeys.EVENT).getOrThrow(ResourceKey.create(CausalityResourceKeys.EVENT, id)).value(), "event copied");
        h.assertTrue(ProfileDefinition.CODEC.encodeStart(ops, profile).getOrThrow().equals(json), "reference did not round trip");
        entries.add("example:missing_event");
        h.assertTrue(ProfileDefinition.CODEC.parse(ops, json).isError(), "unknown event accepted");
        h.succeed();
    }

    static void strategies(GameTestHelper h) {
        RegistryAccess.Frozen lookup = h.getLevel().getServer().registryAccess();
        RegistryOps<JsonElement> ops = lookup.createSerializationContext(JsonOps.INSTANCE);
        JsonObject json = new JsonObject();
        for (FactValue scalar : List.of(new FactValue.Flag(true), new FactValue.Flag(false),
                new FactValue.Number(0), new FactValue.Number(1), new FactValue.Text("1"))) {
            JsonElement encoded = FactValue.CODEC.encodeStart(ops, scalar).getOrThrow();
            h.assertTrue(scalar.equals(FactValue.CODEC.parse(ops, encoded).getOrThrow()), "scalar changed kind: " + scalar);
        }
        JsonElement legacy = JsonParser.parseString("{\"type\":\"causality:add\",\"value\":[\"n\",1]}");
        h.assertTrue(RuleApi.Effect.CODEC.parse(ops, legacy).isError(), "accepted positional add");
        for (String invalid : new String[]{"null", "{}", "[]", "1.25", "2147483648", "-2147483649"}) {
            h.assertTrue(FactValue.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(invalid)).isError(),
                    "Accepted invalid scalar: " + invalid);
        }
        ProfileDefinition defaults = ProfileDefinition.CODEC.parse(ops, json).getOrThrow();
        h.assertTrue(defaults.entries().isEmpty() && !defaults.history().enabled(), "empty profile");
        h.assertTrue(defaults.identity().enabled() && defaults.identity().maxCodepoints() == 16, "default identity");
        JsonObject identity = new JsonObject();
        json.add("identity", identity);
        identity.addProperty("fallback", "causality:anonymous");
        ProfileDefinition profile = ProfileDefinition.CODEC.parse(ops, json).getOrThrow();
        Program plan = Program.compile(profile, lookup);
        Ledger ledger = new Ledger();
        UUID id = new UUID(0, 42);
        h.assertTrue(ledger.credit(plan, id, "Alex").equals("佚名"), "anonymous credit");
        ledger.rename(id, "江月");
        h.assertTrue(ledger.credit(plan, id, "Alex").equals("江月"), "explicit credit");
        ledger.rename(id, "");
        h.assertTrue(ledger.credit(plan, id, "Alex").equals("佚名"), "reset credit");
        identity.addProperty("fallback", "example:missing");
        h.assertTrue(ProfileDefinition.CODEC.parse(ops, json).isError(), "unknown fallback accepted");

        JsonObject input = new JsonObject();
        Codec<SimulationDefinition> codec = SimulationDefinition.CODEC;
        h.assertTrue(codec.parse(ops, input).getOrThrow().resolve().equals(Simulation.DEFAULT), "simulation defaults");
        input.addProperty("provider", "causality:whole_dimension");
        SimulationDefinition definition = codec.parse(ops, input).getOrThrow();
        h.assertTrue(codec.encodeStart(ops, definition).getOrThrow().equals(input), "provider round trip");
        RegionProvider provider = definition.resolve().provider();
        RegionProvider.Region region = provider.locate("a", -100, 0, 32, null);
        h.assertTrue(region.equals(provider.locate("a", 100, 50, 32, null)), "dimension split");
        h.assertTrue(!region.equals(provider.locate("b", -100, 0, 32, null)), "dimensions merged");
        input.addProperty("provider", "example:missing");
        h.assertTrue(codec.parse(ops, input).isError(), "unknown provider accepted");
        h.succeed();
    }

    static void run(GameTestHelper h) {
        try {
            CompoundTag fields =
                    TagParser.parseCompoundFully(
                            """
                            {clock:45L,jobs:{one:{due:49L,parent:2L,signal:'test',actor:'00000000-0000-0000-0000-000000000001',dimension:'minecraft:overworld',x:3,z:-2}},frame:[{dimension:'minecraft:overworld',x:3,z:-2}]}
                            """);
            if (Ledger.CODEC.parse(NbtOps.INSTANCE, fields).isSuccess()) throw new AssertionError("missing stores accepted");
            CompoundTag tag = new Ledger().snapshot();
            tag.merge(fields);
            Ledger ledger = new Ledger(tag);
            CompoundTag snapshot = ledger.snapshot();
            if (ledger.time() != 45
                    || ledger.serial() != 0
                    || ledger.pending() != 1
                    || !snapshot.equals(new Ledger(snapshot).snapshot())
                    || !snapshot.get("frame").equals(tag.get("frame")))
                throw new AssertionError("typed snapshot round trip");
            snapshot.remove("progress");
            if (!ledger.snapshot().contains("progress")) throw new AssertionError("shared snapshot");
            CompoundTag broken = tag.copy();
            broken.getCompoundOrEmpty("journal").getListOrEmpty("tail").add(new CompoundTag());
            if (Ledger.CODEC.parse(NbtOps.INSTANCE, broken).resultOrPartial(_ -> {}).isPresent())
                throw new AssertionError("partially decoded event log accepted");
            broken = tag.copy();
            broken.getCompoundOrEmpty("journal").getListOrEmpty("publications").add(LongTag.valueOf(1L));
            if (Ledger.CODEC.parse(NbtOps.INSTANCE, broken).isSuccess())
                throw new AssertionError("publication points beyond history");
            tag.getCompoundOrEmpty("jobs").getCompoundOrEmpty("one").remove("due");
            if (Ledger.CODEC.parse(NbtOps.INSTANCE, tag).isSuccess())
                throw new AssertionError("missing due accepted");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        JsonObject simulation = new JsonObject();
        simulation.addProperty("sample_ticks", 1.5);
        h.assertTrue(SimulationDefinition.CODEC.parse(JsonOps.INSTANCE, simulation).getOrThrow().sampleTicks() == 1,
                "sample_ticks should use vanilla integer truncation");
        simulation.addProperty("sample_ticks", 0.5);
        h.assertTrue(SimulationDefinition.CODEC.parse(JsonOps.INSTANCE, simulation).isError(),
                "sample_ticks below 1 after truncation should fail");
        h.succeed();
    }
}
