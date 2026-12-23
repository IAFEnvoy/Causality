package com.iafenvoy.causalitytest.testmod;

import com.iafenvoy.causalitytest.probe.CausalityTests;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

@Mod("causality_test")
public final class FixtureMod {
    public FixtureMod(IEventBus bus) {
        bus.addListener(com.iafenvoy.causalitytest.probe.WorldTests::register);
        CausalityTests.register(bus);
    }
}
