package com.iafenvoy.causality.command.server;

import com.iafenvoy.causality.command.ServerCommandManager;
import com.iafenvoy.causality.compat.sect.SectGeography;
import com.iafenvoy.causality.data.simulation.Simulation;
import com.iafenvoy.causality.data.world.SectSite;
import com.iafenvoy.causality.data.world.WorldObject;
import com.iafenvoy.causality.runtime.engine.Ledger;
import com.iafenvoy.causality.runtime.engine.Program;
import com.iafenvoy.causality.runtime.engine.ServerRuntime;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.util.List;
import java.util.Locale;
import java.util.StringJoiner;
import java.util.concurrent.CompletableFuture;

import static com.iafenvoy.causality.Causality.LOGGER;
import static com.iafenvoy.causality.command.ServerCommandManager.report;
import static com.iafenvoy.causality.runtime.engine.ServerRuntime.active;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public final class GeographyCommand {
    private GeographyCommand() {
    }

    public static void register(LiteralArgumentBuilder<CommandSourceStack> root) {
        RequiredArgumentBuilder<CommandSourceStack, String> status = argument("status", StringArgumentType.word())
                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(SITE_FILTERS, b))
                .executes(ctx -> sites(ctx.getSource(), StringArgumentType.getString(ctx, "status")));
        LiteralArgumentBuilder<CommandSourceStack> sites = literal("sites").executes(ctx -> sites(ctx.getSource(), "all")).then(status);
        root.then(literal("geo")
                .requires(ServerCommandManager::admin)
                .executes(ctx -> geography(ctx.getSource(), false))
                .then(literal("sects").executes(ctx -> geography(ctx.getSource(), true)))
                .then(sites));
    }

    private static final List<String> SITE_FILTERS = List.of("all", "ruin", "succession", "virtual", "occupied", "planned", "generated");

    private static int sites(CommandSourceStack source, String filter) {
        filter = filter.toLowerCase(Locale.ROOT);
        if (!SITE_FILTERS.contains(filter)) {
            source.sendFailure(Component.literal("/causality geo sites <" + String.join("|", SITE_FILTERS) + ">"));
            return 0;
        }
        Program plan = active();
        Ledger ledger = Ledger.get();
        if (plan.simulation().sectType() == null) return report(source, "sect_type: —");
        StringJoiner result = new StringJoiner("\n");
        for (SectSite.Holding holding : ledger.holdings(plan)) {
            SectSite site = holding.site();
            Ledger.Origin pos = site.origin();
            WorldObject holder = holding.lastHolder();
            String physical = site.generated() ? "GENERATED" : "PLANNED";
            if (!filter.equals("all")
                    && !holding.use().name().equalsIgnoreCase(filter)
                    && !physical.equalsIgnoreCase(filter)) continue;
            result.add("[" + holding.use() + " / " + physical + "] " + pos.geography().domainName() + " " + site.name() + " → #" + holder.id() + " " + holder.name() + " @ " + pos.dimension() + " " + pos.blockX() + ", " + pos.blockZ());
        }
        if (filter.equals("all") || filter.equals("virtual"))
            for (SectSite.Occupancy row : ledger.sects(plan))
                if (row.site() == null && row.sect().alive())
                    result.add("[VIRTUAL] " + row.sect().region() + " #" + row.sect().id() + " " + row.sect().name());
        return report(source, result.length() == 0 ? filter + ": 0" : result.toString());
    }

    private static int geography(CommandSourceStack source, boolean roster) {
        ServerLevel level = source.getLevel();
        MinecraftServer server = ServerRuntime.server();
        BlockPos pos = BlockPos.containing(source.getPosition());
        if (!Simulation.sectInstalled() || !SectGeography.supports(level)) {
            source.sendFailure(Component.translatable("commands.causality.geo.unsupported"));
            return 0;
        }
        Program plan = active();
        Ledger ledger = Ledger.get();
        String language = plan.simulation().language();
        CompletableFuture<String> query = roster
                ? SectGeography.roster(level, pos.getX(), pos.getZ(), language)
                : SectGeography.at(level, pos.getX(), pos.getZ(), language)
                .thenApply(place -> place.map(g -> g.continentName() + " [" + g.continent() + "] / " + g.domainName() + " [" + g.domain() + "] · " + g.theme() + " · " + g.zone()).orElse("—"));
        query.whenCompleteAsync(
                (text, error) -> {
                    if (active() != plan || server.isStopped() || server.getLevel(level.dimension()) != level || Ledger.get() != ledger)
                        return;
                    if (error == null) report(source, text);
                    else {
                        LOGGER.warn("Sect query failed", error);
                        source.sendFailure(Component.translatable("commands.causality.geo.failed"));
                    }
                },
                server);
        return 1;
    }
}
