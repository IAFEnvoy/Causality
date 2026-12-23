package com.iafenvoy.causality;

import com.iafenvoy.causality.config.CausalitySettings;
import com.iafenvoy.causality.registry.*;
import com.iafenvoy.jupiter.ConfigManager;
import com.iafenvoy.jupiter.ServerConfigManager;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

import java.text.Normalizer;

@Mod(Causality.MOD_ID)
public final class Causality {
    public static final String MOD_ID = "causality";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Causality(IEventBus bus) {
        ConfigManager.getInstance().registerServerConfigHandler(CausalitySettings.SERVER, ServerConfigManager.PermissionChecker.IS_OPERATOR);
        ConfigManager.getInstance().registerServerConfigHandler(CausalitySettings.COMMON, ServerConfigManager.PermissionChecker.IS_OPERATOR);

        CausalityDataComponents.REGISTRY.register(bus);
        CausalityConditionTypes.REGISTRY.register(bus);
        CausalityEffectTypes.REGISTRY.register(bus);
        CausalitySelectorTypes.REGISTRY.register(bus);
        CausalityCalendarSystems.REGISTRY.register(bus);
        CausalityRegionProviders.REGISTRY.register(bus);
        CausalityRegionProviders.SECT_REGISTRY.register(bus);
        CausalityNameFallbacks.REGISTRY.register(bus);
    }

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }

    public static String validate(String raw, int max) {
        if (raw.codePoints().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Control character");
        String name = Normalizer.normalize(raw.strip(), Normalizer.Form.NFC);
        if (name.codePointCount(0, name.length()) > max || !name.matches("[\\p{L}\\p{Nd}_]+(?:[ ·][\\p{L}\\p{Nd}_]+)*"))
            throw new IllegalArgumentException("Invalid name");
        return name;
    }
}
