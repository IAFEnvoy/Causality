package com.iafenvoy.causality.mixin;

import com.iafenvoy.causality.screen.NewWorldProfile;
import com.iafenvoy.causality.screen.ProfileButton;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.core.LayeredRegistryAccess;
import net.minecraft.server.RegistryLayer;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.LevelDataAndDimensions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;

@Mixin(CreateWorldScreen.class)
public abstract class CreateWorldScreenMixin {
    @Unique
    private CreateWorldScreen causality$self() {
        return (CreateWorldScreen) (Object) this;
    }

    @Inject(method = "createWorldAndCleanup", at = @At("HEAD"))
    private void causality$bind(LayeredRegistryAccess<RegistryLayer> finalLayers, LevelDataAndDimensions.WorldDataAndGenSettings worldDataAndGenSettings, Optional<GameRules> gameRules, CallbackInfo ci) {
        NewWorldProfile.select(worldDataAndGenSettings.data(), ProfileButton.selected(this.causality$self().getUiState()));
    }
}
