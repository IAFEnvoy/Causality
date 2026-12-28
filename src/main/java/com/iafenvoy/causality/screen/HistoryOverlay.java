package com.iafenvoy.causality.screen;

import com.iafenvoy.causality.data.history.Almanac;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

import java.lang.ref.WeakReference;

@EventBusSubscriber(Dist.CLIENT)
public final class HistoryOverlay {
    public record Stage(Component label, int percent) {
    }

    private static WeakReference<LevelLoadingScreen> custom = new WeakReference<>(null);

    /**
     * Transfer this frame's presentation to a custom loading screen, including inactive frames.
     */
    public static Stage claim(LevelLoadingScreen screen) {
        if (custom.get() != screen) custom = new WeakReference<>(screen);
        return current();
    }

    private static Stage current() {
        long completed = Almanac.completedAt;
        if (completed != 0)
            return System.nanoTime() - completed < 2_000_000_000L ? new Stage(Component.translatable("causality.history.complete"), 100) : null;
        if (!Almanac.showProgress) return null;
        int chapters = Almanac.progress;
        int simulation = Almanac.simulationProgress;
        if (simulation >= 0)
            return new Stage(Component.translatable("causality.history.simulating", simulation), simulation);
        if (chapters >= 0) return new Stage(Component.translatable("causality.writing", chapters), chapters);
        return new Stage(Component.translatable("causality.history.preparing"), -1);
    }

    @SubscribeEvent
    public static void render(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof LevelLoadingScreen screen)) return;
        if (custom.get() == screen) {
            custom.clear();
            return;
        }
        Stage stage = current();
        if (stage != null)
            event.getGuiGraphics().centeredText(Minecraft.getInstance().font, stage.label(), screen.width / 2, screen.height - 36, -1);
    }
}
