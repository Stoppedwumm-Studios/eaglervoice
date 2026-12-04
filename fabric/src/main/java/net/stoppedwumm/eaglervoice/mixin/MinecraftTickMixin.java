package net.stoppedwumm.eaglervoice.mixin;

import net.stoppedwumm.eaglervoice.GameVoice;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.class_1600", remap = false)
public abstract class MinecraftTickMixin {
    @Inject(method = "method_2954()V", at = @At("RETURN"), remap = false)
    private void eaglervoice$tick(CallbackInfo info) {
        GameVoice.tick(true);
    }
}
