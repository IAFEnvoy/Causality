package com.iafenvoy.causality.command.server;

import com.iafenvoy.causality.runtime.engine.Ledger;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import static com.iafenvoy.causality.Causality.LOGGER;
import static com.iafenvoy.causality.runtime.engine.ServerRuntime.active;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public final class ChoiceCommand {
    private ChoiceCommand() {
    }

    public static void register(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(literal("choose").requires(s -> s.getPlayer() != null && active() != null && !active().choices().isEmpty())
                .then(argument("choice", StringArgumentType.greedyString())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(active().choices(), b))
                        .executes(ChoiceCommand::choose)));
    }

    private static int choose(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack source = c.getSource();
        ServerPlayer player = source.getPlayerOrException();
        String choice = StringArgumentType.getString(c, "choice");
        if (!active().choices().contains(choice)) return 0;
        Ledger ledger = Ledger.get();
        long before = ledger.serial();
        try {
            ledger.fire(active(), Ledger.Origin.of(player), choice, player);
        } catch (RuntimeException ex) {
            LOGGER.warn("Choice" + " rejected:" + " {}", choice, ex);
        }
        boolean changed = before != ledger.serial();
        player.sendSystemMessage(
                Component.translatable(changed ? "causality.accepted" : "causality.refused"));
        return changed ? 1 : 0;
    }
}
