package com.iafenvoy.causality.runtime.history;

import com.iafenvoy.causality.data.history.Almanac;
import com.iafenvoy.causality.data.history.BookIndex;
import com.iafenvoy.causality.network.payload.ReadingS2CPayload;
import com.iafenvoy.causality.runtime.engine.Ledger;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.LinkedList;
import java.util.List;

public final class Books {
    private Books() {
    }

    public static ItemStack print(Almanac book, Ledger ledger) {
        return issue(book, ledger, book.primary(), 1, false);
    }

    public static ItemStack issue(Almanac book, Ledger ledger, String author, int volume, boolean loan) {
        Almanac.Author entry = book.authors().get(author);
        if (entry == null || volume < 1 || loan && entry.loanTicks() == 0) return ItemStack.EMPTY;
        long expiry = loan ? Math.addExact(ledger.time(), entry.loanTicks()) : Long.MAX_VALUE;
        BookIndex index = new BookIndex(Identifier.parse(author), Long.MIN_VALUE, ledger.time(), ledger.serial(), volume, expiry);
        if (ledger.read(index, book).isEmpty()) return ItemStack.EMPTY;
        ItemStack stack = index.apply(new ItemStack(Items.BOOK));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(entry.title() + " · " + entry.name() + " #" + volume));
        return stack;
    }

    public static void open(ServerPlayer player, Almanac book, BookIndex index) {
        Ledger ledger = Ledger.get();
        List<String> pages = book == null ? List.of() : ledger.read(index, book, player.clientInformation().language());
        if (pages.isEmpty()) {
            player.sendSystemMessage(Component.translatable(ledger.time() >= index.expires() ? "causality.expired" : "causality.missing"));
            return;
        }
        Almanac.Author author = book.authors().get(index.author().toString());
        List<String> result = new LinkedList<>();
        result.add(author.title() + "\n\n" + author.name() + "\n\n#" + index.volume());
        result.addAll(pages);
        PacketDistributor.sendToPlayer(player, new ReadingS2CPayload(List.copyOf(result)));
    }

    public static int buy(ServerPlayer player, Almanac book, Ledger ledger, String author, int volume, boolean loan) {
        ItemStack copy = issue(book, ledger, author, volume, loan);
        if (copy.isEmpty()) {
            player.sendSystemMessage(Component.translatable("causality.missing"));
            return 0;
        }
        Inventory inv = player.getInventory();
        ItemStack currency = new ItemStack(loan ? Items.BOOK : Items.EMERALD);
        int available = 0, due = loan ? 1 : book.authors().get(author).price();
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            ItemStack stack = inv.getItem(i);
            if (ItemStack.isSameItemSameComponents(stack, currency)) available += stack.getCount();
        }
        if (available < due) {
            player.sendSystemMessage(loan ? Component.translatable("causality.deposit") : Component.translatable("commands.causality.price", due));
            return 0;
        }
        for (int i = 0; i < Inventory.INVENTORY_SIZE && due > 0; i++)
            if (ItemStack.isSameItemSameComponents(inv.getItem(i), currency))
                due -= inv.removeItem(i, due).getCount();
        inv.placeItemBackInInventory(copy);
        return 1;
    }
}
