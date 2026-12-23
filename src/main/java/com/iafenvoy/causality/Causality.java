package com.iafenvoy.causality;

import com.iafenvoy.causality.config.CausalitySettings;
import com.iafenvoy.causality.runtime.ServerRuntime;
import com.iafenvoy.jupiter.ConfigManager;
import com.iafenvoy.jupiter.ServerConfigManager;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

import java.text.Normalizer;

@Mod(Causality.MOD_ID)
public final class Causality {
    public static final String MOD_ID = "causality";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Causality(IEventBus bus) {
        ConfigManager.getInstance().registerServerConfigHandler(CausalitySettings.SERVER, ServerConfigManager.PermissionChecker.IS_OPERATOR);
        ConfigManager.getInstance().registerServerConfigHandler(CausalitySettings.COMMON, ServerConfigManager.PermissionChecker.IS_OPERATOR);

        BookIndex.TYPES.register(bus);
        ServerRuntime.INSTANCE.register(NeoForge.EVENT_BUS);
    }

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }

    public static String validate(String raw, int max) {
        if (raw.codePoints().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Control character");
        String name = Normalizer.normalize(raw.strip(), Normalizer.Form.NFC);
        if (name.codePointCount(0, name.length()) > max
                || !name.matches("[\\p{L}\\p{Nd}_]+(?:[ ·][\\p{L}\\p{Nd}_]+)*"))
            throw new IllegalArgumentException("Invalid name");
        return name;
    }
}
