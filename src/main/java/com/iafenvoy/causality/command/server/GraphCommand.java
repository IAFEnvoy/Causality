package com.iafenvoy.causality.command.server;

import com.iafenvoy.causality.command.ServerCommandManager;
import com.iafenvoy.causality.runtime.engine.Ledger;
import com.iafenvoy.causality.runtime.engine.ServerRuntime;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;

import java.util.List;

import static com.iafenvoy.causality.command.ServerCommandManager.report;
import static com.iafenvoy.causality.runtime.engine.ServerRuntime.active;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public final class GraphCommand {
    private GraphCommand() {
    }

    public static void register(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(literal("export")
                .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_ADMIN))
                .executes(c -> ServerRuntime.graphs().start(c.getSource())));
        for (String command : List.of("signal", "explain")) {
            root.then(literal(command)
                    .requires(ServerCommandManager::admin)
                    .then(argument("signal", StringArgumentType.greedyString())
                            .executes(c -> signal(c, command))));
        }
    }

    private static int signal(CommandContext<CommandSourceStack> c, String command) {
        CommandSourceStack source = c.getSource();
        ServerPlayer actor = source.getPlayer();
        Ledger ledger = Ledger.get();
        Ledger.Origin origin = actor == null ? Ledger.Origin.WORLD : Ledger.Origin.of(actor);
        try {
            String signal = Identifier.parse(StringArgumentType.getString(c, "signal")).toString();
            if (!active().subscriptions().containsKey(signal))
                throw new IllegalArgumentException("Unknown signal: " + signal);
            String result = command.equals("signal")
                    ? ledger.fire(active(), origin, signal, actor)
                    : ledger.explain(active(), origin, signal, actor);
            ServerRuntime.synchronizeSites(ledger);
            return report(source, result.isEmpty() ? "No applicable scope" : result);
        } catch (RuntimeException ex) {
            source.sendFailure(Component.literal(ex.toString()));
            return 0;
        }
    }
}
