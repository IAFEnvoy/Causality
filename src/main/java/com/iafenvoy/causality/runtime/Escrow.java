package com.iafenvoy.causality.runtime;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Bounded registration deposits. Cancel/withdraw creates durable credits even for offline players.
 */
final class Escrow {
    private final Map<String, CompoundTag> drafts = new TreeMap<>();
    private final Map<String, Integer> refunds = new TreeMap<>();
    private int due;

    void settle(CompoundTag data, Turn turn) {
        if (!turn.costs.isEmpty())
            throw new IllegalStateException("Cannot mix Saturn cost with escrow");
        for (Request request : turn.payments) {
            CompoundTag draft = this.drafts.computeIfAbsent(request.key, k -> data.getCompoundOrEmpty(k).copy());
            String id = String.valueOf(turn.origin.actor());
            switch (request.operation) {
                case "deposit" -> {
                    if (turn.player == null || draft.contains(id) || draft.size() >= 64)
                        throw new IllegalStateException("Unavailable deposit");
                    this.due = Math.addExact(this.due, request.amount);
                    draft.putInt(id, request.amount);
                }
                case "refund" -> {
                    if (!draft.contains(id)) throw new IllegalStateException("No deposit");
                    this.credit(id, draft.getIntOr(id, 0), data);
                    draft.remove(id);
                }
                case "refund_all", "collect" -> {
                    for (String payer : List.copyOf(draft.keySet())) {
                        if (request.operation.equals("refund_all"))
                            this.credit(payer, draft.getIntOr(payer, 0), data);
                        draft.remove(payer);
                    }
                }
                default -> throw new IllegalArgumentException(request.operation);
            }
        }
        if (this.due > 0 && !charge(turn.player, this.due))
            throw new IllegalStateException("Insufficient plain emeralds");
        this.drafts.forEach((key, value) -> {
            if (value.isEmpty()) data.remove(key);
            else data.put(key, value);
        });
        this.refunds.forEach(data::putInt);
    }

    private void credit(String payer, int amount, CompoundTag data) {
        String key = "refund/" + payer;
        this.refunds.put(key, Math.addExact(this.refunds.getOrDefault(key, data.getIntOr(key, 0)), amount));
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

    record Request(String operation, String key, int amount) {
    }
}
