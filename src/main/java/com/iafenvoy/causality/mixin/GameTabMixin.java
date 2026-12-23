package com.iafenvoy.causality.mixin;

import com.iafenvoy.causality.screen.ProfileButton;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.layouts.GridLayout;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.client.gui.screens.worldselection.CreateWorldScreen$GameTab", priority = 900)
public abstract class GameTabMixin {
    // Append to the same grid after vanilla rows, without intercepting another widget.
    @Inject(method = "<init>", at = @At("RETURN"))
    private void causality$profile(CreateWorldScreen helper, CallbackInfo ci, @Local(name = "helper") GridLayout.RowHelper rows) {
        rows.addChild(ProfileButton.create(helper.getUiState()));
    }
}
