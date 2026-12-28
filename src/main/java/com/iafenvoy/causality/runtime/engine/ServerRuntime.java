package com.iafenvoy.causality.runtime.engine;

import com.iafenvoy.causality.compat.sect.SectPublisher;
import com.iafenvoy.causality.data.ProfileDefinition;
import com.iafenvoy.causality.data.history.Almanac;
import com.iafenvoy.causality.data.history.BookIndex;
import com.iafenvoy.causality.data.world.SectSite;
import com.iafenvoy.causality.registry.CausalityDataComponents;
import com.iafenvoy.causality.registry.CausalityDatapackRegistries;
import com.iafenvoy.causality.registry.CausalityResourceKeys;
import com.iafenvoy.causality.runtime.history.Books;
import com.iafenvoy.causality.runtime.history.GraphExport;
import com.iafenvoy.causality.screen.NewWorldProfile;
import com.iafenvoy.saturn.data.trigger.Trigger;
import com.iafenvoy.saturn.event.TriggerRehydrateEvent;
import com.iafenvoy.saturn.runtime.trigger.TriggerDispatcher;
import com.iafenvoy.saturn.runtime.trigger.TriggerSubscription;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.List;
import java.util.Map;

import static com.iafenvoy.causality.Causality.LOGGER;
import static com.iafenvoy.causality.Causality.MOD_ID;

@EventBusSubscriber
public final class ServerRuntime {
    private static final SkipBar SKIP_BAR = new SkipBar();
    private static final Frames FRAMES = new Frames();
    private static final GraphExport GRAPHS = new GraphExport();
    private static Program active;
    private static Ledger publishedLedger;
    private static long publishedRevision, publishedGeography;
    private static boolean publishSites;

    private ServerRuntime() {
    }

    public static MinecraftServer server() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) throw new IllegalStateException("No running Minecraft server");
        if (!server.isSameThread()) throw new IllegalStateException("Server thread required");
        return server;
    }

    public static Program active() {
        return active;
    }

    public static void cancelProgress() {
        SKIP_BAR.close();
    }

    public static GraphExport graphs() {
        return GRAPHS;
    }

    public static void synchronizeSites(Ledger ledger) {
        if (!publishSites || !ledger.initialized()) return;
        long revision = ledger.siteRevision(active);
        if (publishedLedger == ledger && revision == publishedRevision && ledger.geographyRevision() == publishedGeography)
            return;
        List<SectSite.Holding> holdings = ledger.holdings(active);
        for (ServerLevel level : server().getAllLevels()) SectPublisher.publish(level, holdings);
        publishedLedger = ledger;
        publishedRevision = revision;
        publishedGeography = ledger.geographyRevision();
    }

    @SubscribeEvent
    public static void readBook(PlayerInteractEvent.RightClickItem e) {
        BookIndex index = e.getItemStack().get(CausalityDataComponents.BOOK_INDEX.get());
        if (index == null) return;
        e.setCanceled(true);
        e.setCancellationResult(InteractionResult.SUCCESS);
        if (e.getEntity() instanceof ServerPlayer player && active != null)
            Books.open(player, active.history(), index);
    }

    @SubscribeEvent
    public static void loadLevel(LevelEvent.Load e) {
        if (publishSites && e.getLevel() instanceof ServerLevel level) {
            Ledger ledger = Ledger.get();
            if (ledger.initialized()) SectPublisher.publish(level, ledger.holdings(active));
        }
    }

    @SubscribeEvent
    public static void bootstrap(ServerStartingEvent e) {
        MinecraftServer server = e.getServer();
        Ledger ledger = Ledger.get();
        ProfileDefinition profile = CausalityDatapackRegistries.get(server.registryAccess(), CausalityResourceKeys.PROFILE, Identifier.parse(ledger.profile("")));
        Almanac.completedAt = 0;
        Almanac.showProgress = !ledger.initialized() && active.history() != null && profile.presentation().flatMap(ProfileDefinition.Presentation::loading).filter("causality:history"::equals).isPresent();
        try {
            ledger.bootstrapWorld(active);
            if (Almanac.showProgress) Almanac.completedAt = System.nanoTime();
            if (active.simulation().sect())
                for (SectSite.Occupancy entry : ledger.sects(active))
                    if (entry.site() != null) {
                        Ledger.Origin origin = entry.site().origin();
                        String continent = origin.owner("continent", active.simulation());
                        if (continent != null) ledger.remember(continent, origin);
                    }
            synchronizeSites(ledger);
        } finally {
            Almanac.showProgress = false;
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent e) {
        Almanac.completedAt = 0;
        active = null;
        publishSites = false;
        publishedLedger = null;
        publishedRevision = 0;
        SKIP_BAR.close();
        FRAMES.close();
        GRAPHS.close();
    }

    @SubscribeEvent
    public static void start(ServerAboutToStartEvent event) {
        MinecraftServer server = event.getServer();
        RegistryAccess.Frozen registries = server.registryAccess();
        Ledger ledger = Ledger.get();
        Identifier profile = Identifier.parse(ledger.profile(NewWorldProfile.take(server.getWorldData())));
        Program compiled = Program.load(registries, profile);
        ledger.bind(profile.toString(), compiled);
        active = compiled;
        publishSites = compiled.simulation().sectType() != null;
        LOGGER.info("Active profile {} ({} signals)", profile, compiled.subscriptions().size());
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (active == null || !server.tickRateManager().runsNormally()) return;
        Ledger ledger = Ledger.get();
        synchronizeSites(ledger);
        if (!ledger.started()) return;
        SKIP_BAR.update(ledger);
        boolean skipping = ledger.skipping();
        long previous = ledger.time();
        try {
            if (!FRAMES.commit(ledger, active)) return;
            ledger.tick(active);
            synchronizeSites(ledger);
            if (skipping && !ledger.skipping()) SKIP_BAR.finish(ledger);
            if (!skipping && !ledger.fenced() && ledger.time() != previous) FRAMES.sample(ledger, active);
        } catch (RuntimeException ex) {
            LOGGER.error("Rejected simulation at {}", ledger.time(), ex);
        }
    }

    @SubscribeEvent
    public static void rehydrate(TriggerRehydrateEvent event) {
        if (active == null || active.triggers().isEmpty() || !(event.getEntity() instanceof ServerPlayer player))
            return;
        event.rehydrate(MOD_ID, entity -> bindTriggers(player));
    }

    private static void bindTriggers(ServerPlayer player) {
        TriggerDispatcher.clearModule(player.getUUID(), MOD_ID);
        for (Map.Entry<String, Trigger> entry : active.triggers().entrySet()) {
            String signal = entry.getKey();
            TriggerDispatcher.register(new TriggerSubscription(player.getUUID(), MOD_ID, signal, entry.getValue(), input -> input.context().actor() == player, input -> Ledger.get().receive(active, player, signal), false));
        }
    }

    @SubscribeEvent
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && active != null) {
            try {
                Ledger ledger = Ledger.get();
                ledger.begin();
                ledger.receive(active, player, "causality:player_ready");
            } catch (RuntimeException ex) {
                LOGGER.error("Login rule transaction rejected for {}", player.getUUID(), ex);
            }
        }
    }
}
