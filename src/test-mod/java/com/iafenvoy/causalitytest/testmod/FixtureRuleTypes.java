package com.iafenvoy.causalitytest.testmod;

import com.iafenvoy.causality.api.RuleApi;
import com.iafenvoy.causality.registry.CausalityResourceKeys;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

final class FixtureRuleTypes {
    private static final DeferredRegister<MapCodec<? extends RuleApi.Condition>> CONDITIONS = DeferredRegister.create(CausalityResourceKeys.CONDITION_TYPE, "fixture");
    private static final DeferredRegister<MapCodec<? extends RuleApi.Effect>> EFFECTS = DeferredRegister.create(CausalityResourceKeys.EFFECT_TYPE, "fixture");

    static void register(IEventBus bus) {
        CONDITIONS.register("zero", () -> Zero.CODEC);
        EFFECTS.register("add", () -> Add.CODEC);
        CONDITIONS.register(bus);
        EFFECTS.register(bus);
    }

    private record Zero() implements RuleApi.Condition {
        static final MapCodec<Zero> CODEC = MapCodec.unit(new Zero());
        @Override public MapCodec<Zero> codec() { return CODEC; }
        @Override public boolean test(RuleApi.Read c) { return !(c instanceof RuleApi.Write) && c.fact("n").equals(0); }
    }

    private record Add(int delta) implements RuleApi.Effect {
        static final MapCodec<Add> CODEC = Codec.INT.fieldOf("delta").xmap(Add::new, Add::delta);
        @Override public MapCodec<Add> codec() { return CODEC; }

        @Override
        public void apply(RuleApi.Write c) {
            c.set("n", Math.addExact((int) c.fact("n"), this.delta));
        }
    }
}
