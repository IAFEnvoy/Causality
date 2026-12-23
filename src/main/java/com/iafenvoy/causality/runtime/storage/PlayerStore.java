package com.iafenvoy.causality.runtime.storage;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.*;

public final class PlayerStore {
    private final Map<UUID, Identity> identities;
    final Map<String, Map<UUID, Integer>> deposits;
    final Map<UUID, Integer> refunds;

    private static final Codec<Map<UUID, Integer>> BALANCES = Codec.unboundedMap(UUIDUtil.STRING_CODEC, Codec.INT);
    public static final Codec<PlayerStore> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, Identity.CODEC).fieldOf("identities").forGetter(p -> p.identities),
            Codec.unboundedMap(Codec.STRING, BALANCES).fieldOf("deposits").forGetter(p -> p.deposits),
            BALANCES.fieldOf("refunds").forGetter(p -> p.refunds)
    ).apply(i, PlayerStore::new));

    public PlayerStore() {
        this(Map.of(), Map.of(), Map.of());
    }

    private PlayerStore(Map<UUID, Identity> identities, Map<String, Map<UUID, Integer>> deposits, Map<UUID, Integer> refunds) {
        this.identities = new HashMap<>(identities);
        this.deposits = new HashMap<>(deposits);
        this.refunds = new HashMap<>(refunds);
    }

    public Identity get(UUID id) {
        return this.identities.getOrDefault(id, Identity.EMPTY);
    }

    public boolean rename(UUID id, String name) {
        Identity old = this.get(id);
        if (name.equals(old.name)) return false;
        this.identities.put(id, new Identity(name, old.revision + 1, old.count));
        return true;
    }

    public void recordEvents(UUID id, int count) {
        Identity old = this.get(id);
        this.identities.put(id, new Identity(old.name, old.revision, old.count + count));
    }

    public void settle(List<Payment> payments, UUID id, ServerPlayer player) {
        new Escrow().settle(this, payments, id, player);
    }

    public int withdraw(ServerPlayer player) {
        UUID id = player.getUUID();
        int current = this.refunds.getOrDefault(id, 0);
        if (current <= 0) return 0;
        ItemStack stack = new ItemStack(Items.EMERALD, Math.min(64, current));
        int before = stack.getCount();
        player.getInventory().add(stack);
        int paid = before - stack.getCount();
        if (paid == current) this.refunds.remove(id);
        else this.refunds.put(id, current - paid);
        return paid;
    }

    public record Payment(String operation, String key, int amount) {}

    public record Identity(String name, long revision, long count) {
        private static final Identity EMPTY = new Identity("", 0, 0);
        private static final Codec<Identity> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("name").forGetter(Identity::name),
                Codec.LONG.fieldOf("revision").forGetter(Identity::revision),
                Codec.LONG.fieldOf("count").forGetter(Identity::count)
        ).apply(i, Identity::new));
    }
}
