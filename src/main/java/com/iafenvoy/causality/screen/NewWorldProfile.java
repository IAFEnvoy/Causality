package com.iafenvoy.causality.screen;

import com.iafenvoy.causality.config.CausalitySettings;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.storage.WorldData;

import java.util.WeakHashMap;

/**
 * The client and integrated server share the newly created WorldData, not a global next-world flag.
 */
public final class NewWorldProfile {
    private static final WeakHashMap<WorldData, Identifier> PENDING = new WeakHashMap<>();

    private NewWorldProfile() {
    }

    public static synchronized void select(WorldData data, Identifier id) {
        PENDING.put(data, id);
    }

    public static synchronized String take(WorldData data) {
        Identifier selected = PENDING.remove(data);
        return selected == null ? CausalitySettings.SERVER.content.profile.getValue() : selected.toString();
    }
}
