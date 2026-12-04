package net.stoppedwumm.eaglervoice.mixin;

import net.stoppedwumm.eaglervoice.GameVoice;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.class_371", remap = false)
public abstract class HudMixin {
    @Inject(method = "method_9420(F)V", at = @At("RETURN"), remap = false)
    private void eaglervoice$draw(float partialTicks, CallbackInfo info) {
        GameVoice.drawHud(true);
    }
}
