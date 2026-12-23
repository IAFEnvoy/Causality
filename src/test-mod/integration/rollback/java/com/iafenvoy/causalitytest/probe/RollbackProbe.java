package com.iafenvoy.causalitytest.probe;

import cc.sighs.rewind.api.RewindApi;
import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.runtime.engine.Ledger;
import com.iafenvoy.causality.runtime.engine.Program;
import com.iafenvoy.npc.runtime.NpcRuntime;
import com.iafenvoy.npc.state.*;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;

import java.nio.file.Path;
import java.util.UUID;
import java.util.function.Consumer;

/** Explicitly opt-in; never operate on any regular server or client world. */
public final class RollbackProbe implements Consumer<GameTestHelper> {
    public void accept(GameTestHelper test) {
        var server = test.getLevel().getServer();
        Path dir = server.getServerDirectory().toAbsolutePath().normalize();
        Path root = RewindApi.worldRoot(server).toAbsolutePath().normalize();
        Causality.LOGGER.info("Rollback sandbox {} / {}", dir, root);
        if (!dir.endsWith(Path.of("build", "rollback-probe")) || !root.startsWith(dir) || root.equals(dir))
            throw new IllegalStateException("Not an isolated GameTest world");
        var actor = new UUID(0, 71);
        var plan = Program.load(server.registryAccess(), Identifier.parse("example:assembly"));
        var ledger = Ledger.get();
        ledger.rename(actor,"A");
        ledger.fire(plan,Ledger.Origin.WORLD,"example:setup",null);
        ledger.fire(plan,Ledger.Origin.WORLD,"example:open",null);
        var npc = NpcRuntime.getOrCreate(server);
        npc.state().setVariable(VarScope.INSTANCE,null,"probe","phase",VarValue.of(1));
        var before = ledger.snapshot();
        String slot = RewindApi.DEFAULT_SLOT;
        var save = RewindApi.createCheckpoint(server,slot);
        test.assertTrue(save.success,save.describe());
        ledger.rename(actor,"B");
        ledger.fire(plan,Ledger.Origin.WORLD,"example:retire",null);
        npc.state().setVariable(VarScope.INSTANCE,null,"probe","phase",VarValue.of(2));
        var future = ledger.snapshot();
        var restore = RewindApi.rollbackInPlace(server,slot);
        test.assertTrue(restore.success && restore.inPlace,restore.describe());
        test.runAfterDelay(2, () -> {
            var current=Ledger.get(); var runtime=NpcRuntime.getOrCreate(server).state(); var actual=NpcState.get(server);
            Causality.LOGGER.info("ROLLBACK_CHECK ledgerReplaced={} equal={} credit={} npcSame={} npcRuntime={} npcStorage={}",
                    current!=ledger,before.equals(current.snapshot()),current.credit(plan,actor,"unknown"),runtime==actual,
                    runtime.variable(VarScope.INSTANCE,null,"probe","phase"),actual.variable(VarScope.INSTANCE,null,"probe","phase"));
            test.assertTrue(before.equals(current.snapshot()),"Causality drift after restore");
            var replay = new Ledger(current.snapshot());
            replay.rename(actor,"B");
            replay.fire(plan,Ledger.Origin.WORLD,"example:retire",null);
            test.assertTrue(future.equals(replay.snapshot()),"Replay diverged");
            var branch = new Ledger(current.snapshot());
            branch.fire(plan,Ledger.Origin.WORLD,"example:delay",null);
            test.assertTrue(branch.instances().getFirst().active() && !replay.instances().getFirst().active(),"Branch failed");
            test.assertTrue(runtime==actual && VarValue.of(1).equals(actual.variable(VarScope.INSTANCE,null,"probe","phase")),"NPCO stale runtime or lost state");
            test.succeed();
        });
    }
}
