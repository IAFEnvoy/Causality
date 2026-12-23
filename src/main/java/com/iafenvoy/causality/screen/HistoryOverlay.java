package com.iafenvoy.causality.screen;

import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.data.Almanac;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

@EventBusSubscriber(Dist.CLIENT)
public final class HistoryOverlay {
    @SubscribeEvent
    public static void render(ScreenEvent.Render.Post event) {
        int progress = Almanac.progress;
        if (Almanac.showProgress
                && progress >= 0
                && event.getScreen() instanceof LevelLoadingScreen screen)
            event.getGuiGraphics()
                    .centeredText(
                            Minecraft.getInstance().font,
                            Component.translatable("causality.writing", progress),
                            screen.width / 2,
                            screen.height - 36,
                            -1);
    }
}
