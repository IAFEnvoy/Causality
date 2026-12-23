package com.iafenvoy.causality.runtime.storage;

import com.iafenvoy.causality.runtime.storage.PlayerStore.Payment;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Bounded registration deposits. Cancel/withdraw creates durable credits even for offline players.
 */
final class Escrow {
    private final Map<String, Map<UUID, Integer>> drafts = new TreeMap<>();
    private final Map<UUID, Integer> refunds = new TreeMap<>();
    private int due;

    void settle(PlayerStore data, List<Payment> payments, UUID id, ServerPlayer player) {
        for (Payment request : payments) {
            Map<UUID, Integer> draft = this.drafts.computeIfAbsent(request.key(), k -> new TreeMap<>(data.deposits.getOrDefault(k, Map.of())));
            switch (request.operation()) {
                case "deposit" -> {
                    if (player == null || id == null || draft.containsKey(id) || draft.size() >= 64)
                        throw new IllegalStateException("Unavailable deposit");
                    this.due = Math.addExact(this.due, request.amount());
                    draft.put(id, request.amount());
                }
                case "refund" -> {
                    if (id == null || !draft.containsKey(id)) throw new IllegalStateException("No deposit");
                    this.credit(id, draft.getOrDefault(id, 0), data);
                    draft.remove(id);
                }
                case "refund_all", "collect" -> {
                    for (UUID payer : List.copyOf(draft.keySet())) {
                        if (request.operation().equals("refund_all"))
                            this.credit(payer, draft.getOrDefault(payer, 0), data);
                        draft.remove(payer);
                    }
                }
                default -> throw new IllegalArgumentException(request.operation());
            }
        }
        if (this.due > 0 && !charge(player, this.due))
            throw new IllegalStateException("Insufficient plain emeralds");
        this.drafts.forEach((key, value) -> {
            if (value.isEmpty()) data.deposits.remove(key);
            else data.deposits.put(key, Map.copyOf(value));
        });
        data.refunds.putAll(this.refunds);
    }

    private void credit(UUID payer, int amount, PlayerStore data) {
        this.refunds.put(payer, Math.addExact(this.refunds.getOrDefault(payer, data.refunds.getOrDefault(payer, 0)), amount));
    }

    private static boolean charge(ServerPlayer player, int amount) {
        Inventory inv = player.getInventory();
        ItemStack currency = new ItemStack(Items.EMERALD);
        int total = 0;
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            ItemStack stack = inv.getItem(i);
            if (ItemStack.isSameItemSameComponents(stack, currency)) total += stack.getCount();
        }
        if (total < amount) return false;
        for (int i = 0; i < Inventory.INVENTORY_SIZE && amount > 0; i++)
            if (ItemStack.isSameItemSameComponents(inv.getItem(i), currency))
                amount -= inv.removeItem(i, amount).getCount();
        return true;
    }
}
