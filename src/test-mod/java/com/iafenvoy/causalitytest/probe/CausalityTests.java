package com.iafenvoy.causalitytest.probe;

import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.api.CausalityTime;
import com.iafenvoy.causality.data.simulation.Simulation;
import com.iafenvoy.causality.runtime.engine.Ledger;
import com.iafenvoy.causality.runtime.engine.ServerRuntime;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHooks;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.*;
import java.util.function.Consumer;

public final class CausalityTests {
    public static void register(IEventBus bus) {
        if (!GameTestHooks.isGametestEnabled()) return;
        Identifier id = Causality.id("first_visit");
        DeferredRegister<Consumer<GameTestHelper>> tests =
                DeferredRegister.create(Registries.TEST_FUNCTION, Causality.MOD_ID);
        Map<String, Consumer<GameTestHelper>> cases = new TreeMap<>();
        cases.put(
                "current_server",
                test -> {
                    MinecraftServer server = test.getLevel().getServer();
                    if (ServerRuntime.server() != server
                            || Ledger.get().time() != CausalityTime.now())
                        throw new AssertionError("Wrong server or clock");
                    CommandDispatcher<CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
                    try {
                        dispatcher.execute("causality time", server.createCommandSourceStack());
                    } catch (CommandSyntaxException ex) {
                        throw new AssertionError(ex);
                    }
                    test.succeed();
                });
        try {
            Class<? extends Consumer> probe = Class.forName("com.iafenvoy.causalitytest.probe.RollbackProbe").asSubclass(Consumer.class);
            cases.put("rollback_probe", probe.getConstructor().newInstance());
        } catch (ClassNotFoundException ignored) {
            // Optional isolated integration source set.
        } catch (ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
        cases.put("rule_types", RuleTests::unified);
        cases.put("rule_references", RuleTests::references);
        cases.put("extensions", WorldTests::extensions);
        cases.put("compat_updates", UpgradeTests::compatibility);
        cases.put("timer_recovery", UpgradeTests::recovery);
        cases.put("parallel_instances", InstanceTests::instances);
        cases.put("instance_due", InstanceTests::due);
        cases.put("assembly", WorldTests::assembly);
        cases.put("tiers", WorldTests::tiers);
        cases.put("parallel", WorldTests::parallel);
        cases.put("regional", WorldTests::regional);
        cases.put("strategies", CodecTests::strategies);
        cases.put("holders", CodecTests::holders);
        cases.put("codec", CodecTests::run);
        cases.put("first_visit", EventTests::run);
        cases.put("festival", EventTests::festival);
        cases.put("cup", EventTests::cup);
        if (Simulation.sectInstalled()) {
            cases.put("atlas", AtlasTest::run);
            cases.put("lineage", AtlasTest::lineage);
        }
        cases.put("regions", SchedulerTests::regions);
        cases.put("escrow", EventTests::escrow);
        cases.put("growth", HistoryTests::growth);
        cases.put("civilization", HistoryTests::civilization);
        cases.put("cycle", CalendarTests::cycle);
        cases.put("eras", CalendarTests::eras);
        cases.put("gregorian", CalendarTests::gregorian);
        cases.put("calendar", CalendarTests::calendar);
        cases.put("hundred", GraphTests::hundred);
        cases.put("export", GraphTests::export);
        cases.put("books", HistoryTests::books);
        cases.put("frames", SchedulerTests::frames);
        cases.put("backlog", SchedulerTests::backlog);
        cases.forEach((name, test) -> tests.register(name, () -> test));
        tests.register(bus);
        bus.addListener(
                (RegisterGameTestsEvent e) -> {
                    Holder<TestEnvironmentDefinition<?>> env =
                            e.registerEnvironment(
                                    id, new TestEnvironmentDefinition.AllOf(List.of()));
                    for (String name : cases.keySet()) {
                        Identifier key = Causality.id(name);
                        e.registerTest(
                                key,
                                new FunctionGameTestInstance(
                                        ResourceKey.create(Registries.TEST_FUNCTION, key),
                                        new TestData<>(
                                                env,
                                                Identifier.parse("causality_test:gametest/empty"),
                                                name.equals("atlas") ? 50000 : 100,
                                                0,
                                                true)));
                    }
                });
    }
}
