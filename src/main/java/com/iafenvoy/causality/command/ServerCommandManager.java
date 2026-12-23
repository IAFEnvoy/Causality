package com.iafenvoy.causality.command;

import com.iafenvoy.causality.command.server.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.permissions.Permissions;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import static com.iafenvoy.causality.Causality.MOD_ID;
import static net.minecraft.commands.Commands.literal;

@EventBusSubscriber
public final class ServerCommandManager {
    private ServerCommandManager() {
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        LiteralArgumentBuilder<CommandSourceStack> root = literal(MOD_ID);
        GeographyCommand.register(root);
        ObjectsCommand.register(root);
        TimeCommand.register(root);
        GraphCommand.register(root);
        BookCommand.register(root);
        ChoiceCommand.register(root);
        DiagnosticsCommand.register(root);
        IdentityCommand.register(root);
        event.getDispatcher().register(root);
    }

    public static boolean admin(CommandSourceStack source) {
        return source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    public static int report(CommandSourceStack source, String text) {
        source.sendSuccess(() -> Component.literal(text.substring(0, Math.min(12000, text.length()))), false);
        return 1;
    }
}
