package com.iafenvoy.causality.command.server;

import com.iafenvoy.causality.command.ServerCommandManager;
import com.iafenvoy.causality.data.world.WorldObject;
import com.iafenvoy.causality.runtime.engine.Ledger;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;

import java.util.List;
import java.util.StringJoiner;

import static com.iafenvoy.causality.command.ServerCommandManager.report;
import static com.iafenvoy.causality.runtime.engine.ServerRuntime.active;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public final class ObjectsCommand {
    private ObjectsCommand() {
    }

    public static void register(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(literal("objects")
                .requires(ServerCommandManager::admin)
                .executes(ObjectsCommand::list)
                .then(argument("id", LongArgumentType.longArg(1))
                        .executes(ObjectsCommand::inspect)));
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        Ledger ledger = Ledger.get();
        List<WorldObject> list = ledger.objects(active(), false);
        StringJoiner lines = new StringJoiner("\n");
        lines.add("Active: " + list.size());
        for (WorldObject obj : list)
            lines.add("#" + obj.id() + " " + obj.name() + " · " + obj.region() + " " + obj.stats());
        return report(c.getSource(), lines.toString());
    }

    private static int inspect(CommandContext<CommandSourceStack> c) {
        Ledger ledger = Ledger.get();
        return report(c.getSource(),
                ledger.object(active(), Long.toString(LongArgumentType.getLong(c, "id")))
                        .map(o -> "#" + o.id() + " " + o.name() + " / " + o.type() + " · " + o.region() + "\n" + ledger.calendar().at(o.born()) + " → " + (o.alive() ? "…" : ledger.calendar().at(o.death())) + "\n" + o.stats() + "\n" + "Relations:" + " " + o.relations() + "\n" + "Parent:" + " " + o.parent() + " · events" + " #" + o.origin() + " → #" + o.lastEvent() + "\n" + "Recent:" + " " + ledger.objectHistory(o.id(), Long.MAX_VALUE, 12))
                        .orElse("No such object"));
    }
}
