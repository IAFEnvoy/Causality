package com.iafenvoy.causality.command.server;

import com.iafenvoy.causality.api.CausalityTime;
import com.iafenvoy.causality.data.calendar.WorldCalendar;
import com.iafenvoy.causality.runtime.engine.Ledger;
import com.iafenvoy.causality.runtime.engine.ServerRuntime;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.permissions.Permissions;

import static com.iafenvoy.causality.command.ServerCommandManager.report;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public final class TimeCommand {
    private TimeCommand() {
    }

    public
    static void register(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(literal("time").executes(TimeCommand::time));
        root.then(literal("skip")
                .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_ADMIN))
                .then(literal("cancel").executes(TimeCommand::cancel))
                .then(argument("duration", StringArgumentType.word())
                        .executes(TimeCommand::skip)));
    }

    private static int time(CommandContext<CommandSourceStack> c) {
        Ledger ledger = Ledger.get();
        WorldCalendar.Date date = ledger.calendar().at(ledger.time());
        return report(c.getSource(), date + " +" + date.tickOfDay() + "t" + (ledger.skipping() ? " → " + ledger.calendar().targetLabel(ledger.target()) : ""));
    }

    private static int cancel(CommandContext<CommandSourceStack> c) {
        CommandSourceStack source = c.getSource();
        if (!CausalityTime.cancel()) {
            source.sendFailure(Component.translatable("causality.skip.idle"));
            return 0;
        }
        if (CausalityTime.skipping()) {
            source.sendSuccess(() -> Component.translatable("causality.skip.draining"), true);
        } else {
            ServerRuntime.cancelProgress();
            source.sendSuccess(() -> Component.translatable("causality.skip.cancelled"), true);
        }
        return 1;
    }

    private static int skip(CommandContext<CommandSourceStack> c) {
        CommandSourceStack source = c.getSource();
        try {
            long end = CausalityTime.skip(StringArgumentType.getString(c, "duration"));
            source.sendSuccess(() -> Component.translatable(
                    "causality.skip.start",
                    CausalityTime.calendar().targetLabel(end),
                    Long.toString(end)), true);
            return 1;
        } catch (IllegalArgumentException | ArithmeticException | IllegalStateException ex) {
            source.sendFailure(Component.translatable("causality.skip.invalid"));
            return 0;
        }
    }
}
