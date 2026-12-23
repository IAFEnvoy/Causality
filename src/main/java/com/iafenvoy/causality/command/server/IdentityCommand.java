package com.iafenvoy.causality.command.server;

import com.iafenvoy.causality.registry.CausalityResourceKeys;
import com.iafenvoy.causality.runtime.engine.Ledger;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

import static com.iafenvoy.causality.Causality.validate;
import static com.iafenvoy.causality.runtime.engine.ServerRuntime.active;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public final class IdentityCommand {
    private IdentityCommand() {
    }

    public static void register(LiteralArgumentBuilder<CommandSourceStack> root) {
        RequiredArgumentBuilder<CommandSourceStack, String> input = argument("name", StringArgumentType.greedyString())
                .executes(c -> name(c.getSource(), StringArgumentType.getString(c, "name")));
        root.then(literal("name").requires(s -> s.getPlayer() != null && active() != null && active().identity().enabled())
                .executes(c -> name(c.getSource(), null)).then(literal("reset").executes(c -> name(c.getSource(), "")))
                .then(literal("set").then(input)));
        root.then(literal("status").requires(s -> s.getPlayer() != null).executes(IdentityCommand::status));
    }

    private static int name(CommandSourceStack source, String input) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        Ledger ledger = Ledger.get();
        UUID uuid = player.getUUID();
        if (input != null) {
            try {
                ledger.rename(uuid, input.isEmpty() ? "" : validate(input, active().identity().maxCodepoints()));
            } catch (IllegalArgumentException ex) {
                source.sendFailure(Component.translatable("commands.causality.invalid", active().identity().maxCodepoints()));
                return 0;
            }
        }
        String value = ledger.credit(active(), uuid, player.getGameProfile().name());
        source.sendSuccess(() -> Component.translatable("commands.causality.name", value), false);
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack source = c.getSource();
        Ledger ledger = Ledger.get();
        long count = ledger.count(source.getPlayerOrException().getUUID());
        source.sendSuccess(() -> Component.translatable("commands.causality.status", CausalityResourceKeys.profileName(
                Identifier.parse(ledger.profile("causality:default"))), count), false);
        return 1;
    }
}
