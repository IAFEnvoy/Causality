package com.iafenvoy.causality.runtime.engine;

import com.iafenvoy.causality.api.SkipSettlement;
import com.iafenvoy.causality.data.calendar.WorldCalendar;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;

import java.util.List;
import java.util.UUID;

/**
 * Ephemeral UI: progress is reconstructed from the saved ledger, never a wall clock.
 */
final class SkipBar {
    private ServerBossEvent bar;
    private int linger;

    void update(Ledger ledger) {
        if (!ledger.skipping()) {
            if (this.bar != null && --this.linger <= 0) this.close();
            return;
        }
        long start = ledger.skipStart(), end = ledger.target(), now = ledger.time();
        float fraction = (float) (now - start) / (end - start);
        SkipSettlement.State state = ledger.settlement();
        if (!state.participants().isEmpty()) {
            double sum = fraction;
            for (long t : state.participants().values()) sum += (double) (t - start) / (end - start);
            fraction = Math.min(0.999f, (float) (sum / (1 + state.participants().size())));
        }
        WorldCalendar calendar = ledger.calendar();
        MutableComponent name = Component.translatable(
                "causality.skip.running",
                calendar.at(now).toString(),
                calendar.targetLabel(end),
                Math.min(99, (int) (100 * fraction)));
        if (state.blocked().isPresent())
            name = Component.translatable("causality.skip.blocked", state.blocked().get().toString());
        else if (now == end)
            name = Component.translatable("causality.skip.settling", (int) (100 * fraction),
                    ledger.pendingSettlement().map(Object::toString).orElse(""));
        if (this.bar == null)
            this.bar = new ServerBossEvent(UUID.randomUUID(), name, BossEvent.BossBarColor.BLUE, BossEvent.BossBarOverlay.PROGRESS);
        this.linger = 0;
        this.bar.setName(name);
        this.bar.setProgress(fraction);
        List<ServerPlayer> online = ServerRuntime.server().getPlayerList().getPlayers();
        for (ServerPlayer player : this.bar.getPlayers())
            if (!online.contains(player))
                this.bar.removePlayer(player);
        for (ServerPlayer player : online)
            if (!this.bar.getPlayers().contains(player))
                this.bar.addPlayer(player);
    }

    void finish(Ledger ledger) {
        if (this.bar == null) return;
        this.bar.setProgress(1);
        this.bar.setName(Component.translatable(
                "causality.skip.done", ledger.calendar().at(ledger.time()).toString()));
        this.linger = 40;
    }

    void close() {
        if (this.bar != null) this.bar.removeAllPlayers();
        this.bar = null;
    }
}
