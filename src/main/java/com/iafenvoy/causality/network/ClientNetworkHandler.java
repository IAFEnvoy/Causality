package com.iafenvoy.causality.network;

import com.iafenvoy.causality.network.payload.ReadingS2CPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;

public final class ClientNetworkHandler {
    public static void onReading(ReadingS2CPayload payload, IPayloadContext context) {
        Minecraft mc = Minecraft.getInstance();
        List<Component> pages = new ArrayList<>();
        for (String passage : payload.pages()) {
            List<FormattedText> lines = mc.font.getSplitter().splitLines(passage, 114, Style.EMPTY);
            for (int i = 0; i < lines.size(); i += 13) {
                StringJoiner page = new StringJoiner("\n");
                for (FormattedText line : lines.subList(i, Math.min(i + 13, lines.size())))
                    page.add(line.getString());
                pages.add(Component.literal(page.toString()));
            }
        }
        mc.setScreen(new BookViewScreen(new BookViewScreen.BookAccess(pages)));
    }
}
