package com.iafenvoy.atlasfixture;

import com.llamalad7.mixinextras.sugar.Local;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.WorldLoader;
import net.minecraft.world.level.dimension.LevelStem;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

// Vanilla GameTest deliberately passes an empty dimension registry to bake.
@Mixin(GameTestServer.class)
abstract class TestDimensionsMixin {
    // The default flat test disables structures, which also disables Sect forecasts.
    @ModifyArg(
            method = "<clinit>",
            index = 1,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/levelgen/WorldOptions;<init>(JZZ)V"))
    private static boolean enableStructures(boolean disabled) {
        return true;
    }

    @ModifyArg(
            method = "lambda$create$1",
            index = 0,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/levelgen/WorldDimensions;bake(Lnet/minecraft/core/Registry;)Lnet/minecraft/world/level/levelgen/WorldDimensions$Complete;"))
    private static Registry<LevelStem> includeDimensions(
            Registry<LevelStem> empty,
            @Local(argsOnly = true) WorldLoader.DataLoadContext context) {
        return context.datapackDimensions().lookupOrThrow(Registries.LEVEL_STEM);
    }
}
