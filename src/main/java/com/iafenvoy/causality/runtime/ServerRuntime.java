package com.iafenvoy.causality.runtime;

import com.iafenvoy.causality.BookIndex;
import com.iafenvoy.causality.SectSite;
import com.iafenvoy.causality.compat.sect.SectPublisher;
import com.iafenvoy.causality.data.Almanac;
import com.iafenvoy.causality.data.ProfileDefinition;
import com.iafenvoy.causality.registry.CausalityDatapackRegistries;
import com.iafenvoy.causality.registry.CausalityResourceKeys;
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
import net.neoforged.bus.api.IEventBus;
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

public final class ServerRuntime {
    public static final ServerRuntime INSTANCE = new ServerRuntime();

    private ServerRuntime() {
    }

    public static MinecraftServer server() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) throw new IllegalStateException("No running Minecraft server");
        if (!server.isSameThread()) throw new IllegalStateException("Server thread required");
        return server;
    }

    public static Program active() {
        return INSTANCE.active;
    }

    public void cancelProgress() {
        this.skipBar.close();
    }

    public GraphExport graphs() {
        return this.graphs;
    }

    private final SkipBar skipBar = new SkipBar();
    private Program active;
    private Ledger publishedLedger;
    private long publishedRevision;
    private boolean publishSites;

    public void synchronizeSites(Ledger ledger) {
        if (!this.publishSites || !ledger.initialized()) return;
        long revision = ledger.siteRevision(this.active);
        if (this.publishedLedger == ledger && revision == this.publishedRevision) return;
        List<SectSite.Holding> holdings = ledger.holdings(this.active);
        for (ServerLevel level : server().getAllLevels()) SectPublisher.publish(level, holdings);
        this.publishedLedger = ledger;
        this.publishedRevision = revision;
    }

    private final Frames frames = new Frames();
    private final GraphExport graphs = new GraphExport();

    public void register(IEventBus bus) {
        bus.addListener(this::readBook);

        bus.addListener(this::start);
        bus.addListener(this::loadLevel);
        bus.addListener(this::bootstrap);
        bus.addListener(this::tick);
        bus.addListener(this::stop);
        bus.addListener(this::login);
        bus.addListener(this::rehydrate);
    }

    private void readBook(PlayerInteractEvent.RightClickItem e) {
        BookIndex index = e.getItemStack().get(BookIndex.TYPE.get());
        if (index == null) return;
        e.setCanceled(true);
        e.setCancellationResult(InteractionResult.SUCCESS);
        if (e.getEntity() instanceof ServerPlayer player && this.active != null)
            Books.open(player, this.active.history(), index);
    }

    private void loadLevel(LevelEvent.Load e) {
        if (this.publishSites && e.getLevel() instanceof ServerLevel level) {
            Ledger ledger = Ledger.get();
            if (ledger.initialized()) SectPublisher.publish(level, ledger.holdings(this.active));
        }
    }

    private void bootstrap(ServerStartingEvent e) {
        MinecraftServer server = e.getServer();
        Ledger ledger = Ledger.get();
        ProfileDefinition profile = CausalityDatapackRegistries.get(server.registryAccess(), CausalityResourceKeys.PROFILE,
                Identifier.parse(ledger.profile("")));
        Almanac.showProgress = profile.presentation().flatMap(p -> p.loading()).filter("causality:history"::equals).isPresent();
        try {
            ledger.bootstrapWorld(this.active);
            if (this.active.simulation().sect())
                for (SectSite.Occupancy entry : ledger.sects(this.active))
                    if (entry.site() != null) {
                        Ledger.Origin origin = entry.site().origin();
                        String continent = origin.owner("continent", this.active.simulation());
                        if (continent != null) ledger.remember(continent, origin);
                    }
            this.synchronizeSites(ledger);
        } finally {
            Almanac.showProgress = false;
        }
    }

    private void stop(ServerStoppedEvent e) {
        this.active = null;
        this.publishSites = false;
        this.publishedLedger = null;
        this.skipBar.close();
        this.frames.close();
        this.graphs.close();
    }

    private void start(ServerAboutToStartEvent event) {
        MinecraftServer server = event.getServer();
        RegistryAccess.Frozen registries = server.registryAccess();
        Ledger ledger = Ledger.get();
        Identifier profile = Identifier.parse(ledger.profile(NewWorldProfile.take(server.getWorldData())));
        Program compiled = Program.load(registries, profile);
        ledger.bind(profile.toString(), compiled);
        this.active = compiled;
        this.publishSites = compiled.simulation().sectType() != null;
        LOGGER.info("Active profile {} ({} signals)", profile, compiled.subscriptions().size());
    }

    private void tick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (this.active == null || !server.tickRateManager().runsNormally()) return;
        Ledger ledger = Ledger.get();
        this.synchronizeSites(ledger);
        if (!ledger.started()) return;
        this.skipBar.update(ledger);
        boolean skipping = ledger.skipping();
        long previous = ledger.time();
        try {
            if (!this.frames.commit(ledger, this.active)) return;
            ledger.tick(this.active);
            this.synchronizeSites(ledger);
            if (skipping && !ledger.skipping()) this.skipBar.finish(ledger);
            if (!skipping && !ledger.fenced() && ledger.time() != previous) this.frames.sample(ledger, this.active);
        } catch (RuntimeException ex) {
            LOGGER.error("Rejected simulation at {}", ledger.time(), ex);
        }
    }

    private void rehydrate(TriggerRehydrateEvent event) {
        if (this.active == null || this.active.triggers().isEmpty() || !(event.getEntity() instanceof ServerPlayer player))
            return;
        event.rehydrate(MOD_ID, entity -> this.bindTriggers(player));
    }

    private void bindTriggers(ServerPlayer player) {
        TriggerDispatcher.clearModule(player.getUUID(), MOD_ID);
        for (Map.Entry<String, Trigger> entry : this.active.triggers().entrySet()) {
            String signal = entry.getKey();
            TriggerDispatcher.register(new TriggerSubscription(player.getUUID(), MOD_ID, signal, entry.getValue(),
                    input -> input.context().actor() == player, input -> Ledger.get().receive(this.active, player, signal),
                    false));
        }
    }

    private void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && this.active != null) {
            try {
                Ledger ledger = Ledger.get();
                ledger.begin();
                ledger.receive(this.active, player, "causality:player_ready");
            } catch (RuntimeException ex) {
                LOGGER.error("Login rule transaction rejected for {}", player.getUUID(), ex);
            }
        }
    }
}
