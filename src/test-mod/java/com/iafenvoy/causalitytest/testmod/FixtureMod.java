package com.iafenvoy.causalitytest.testmod;

import com.iafenvoy.causalitytest.probe.CausalityTests;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

@Mod("causality_test")
public final class FixtureMod {
    public FixtureMod(IEventBus bus) {
        FixtureRuleTypes.register(bus);
        CausalityTests.register(bus);
    }
}
