package com.iafenvoy.causality.command.server;

import com.iafenvoy.causality.api.ScopedHistory;
import com.iafenvoy.causality.command.ServerCommandManager;
import com.iafenvoy.causality.runtime.engine.Ledger;
import com.iafenvoy.causality.runtime.engine.Program;
import com.iafenvoy.causality.runtime.engine.ServerRuntime;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;

import java.util.List;

import static com.iafenvoy.causality.command.ServerCommandManager.report;
import static com.iafenvoy.causality.runtime.engine.ServerRuntime.active;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public final class DiagnosticsCommand {
    private DiagnosticsCommand() {
    }

    public static void register(LiteralArgumentBuilder<CommandSourceStack> root) {
        LiteralArgumentBuilder<CommandSourceStack> failed = literal("failed").requires(ServerCommandManager::admin);
        failed.then(literal("list").executes(c -> report(c.getSource(), Ledger.get().failedJobs(0)))
                .then(argument("after", LongArgumentType.longArg(0)).executes(c ->
                        report(c.getSource(), Ledger.get().failedJobs(LongArgumentType.getLong(c, "after"))))));
        for (String operation : List.of("inspect", "retry", "discard"))
            failed.then(literal(operation).then(argument("id", LongArgumentType.longArg(1)).executes(c -> {
                long job = LongArgumentType.getLong(c, "id");
                Ledger ledger = Ledger.get();
                if (operation.equals("inspect")) return report(c.getSource(), ledger.inspectFailure(job));
                if (!ledger.resolveFailure(active(), job, operation.equals("retry"))) {
                    c.getSource().sendFailure(Component.literal("Rejected: " + ledger.inspectFailure(job)));
                    return 0;
                }
                return report(c.getSource(), operation + " #" + job);
            })));
        root.then(failed);
        root.then(literal("preview")
                .requires(ServerCommandManager::admin)
                .then(argument("seed", LongArgumentType.longArg())
                        .executes(DiagnosticsCommand::preview)));
        root.then(literal("validate")
                .requires(ServerCommandManager::admin)
                .executes(DiagnosticsCommand::validate));
        RequiredArgumentBuilder<CommandSourceStack, Long> id = argument("id", LongArgumentType.longArg(1))
                .executes(c -> {
                    CommandSourceStack source = c.getSource();
                    return report(source, Ledger.get().trace(LongArgumentType.getLong(c, "id")));
                });
        root.then(literal("trace").requires(ServerCommandManager::admin).then(id));
    }

    private static int preview(CommandContext<CommandSourceStack> c) {
        if (active().simulation().sectType() != null)
            return report(c.getSource(), "Sect preview requires a matching world generator and seed");
        Ledger copy = new Ledger();
        copy.bootstrap(active(), LongArgumentType.getLong(c, "seed"));
        StringBuilder result = new StringBuilder("T0: " + copy.pending() + " scheduled");
        for (long i = 1; i <= Math.min(32, copy.serial()); i++)
            result.append("\n#").append(i).append(' ').append(copy.trace(i));
        return report(c.getSource(), result.toString());
    }

    private static int validate(CommandContext<CommandSourceStack> c) {
        MinecraftServer server = ServerRuntime.server();
        Ledger ledger = Ledger.get();
        Program compiled = Program.load(server.registryAccess(), Identifier.parse(ledger.profile("")));
        ledger.validateVersion(compiled.version());
        return report(c.getSource(), compiled.version() + " tick=" + ledger.time() + " events=" + ledger.serial() + " scopedHistory=" + ScopedHistory.of(server).highWater() + " pending=" + ledger.pending() + " failed=" + ledger.failures());
    }
}
