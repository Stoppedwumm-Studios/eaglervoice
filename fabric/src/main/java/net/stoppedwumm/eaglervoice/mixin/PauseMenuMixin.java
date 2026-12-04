package net.stoppedwumm.eaglervoice.mixin;

import net.stoppedwumm.eaglervoice.GameVoice;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.class_385", remap = false)
public abstract class PauseMenuMixin {
    @Inject(method = "method_1025(IIF)V", at = @At("RETURN"), remap = false)
    private void eaglervoice$draw(int mouseX, int mouseY, float partialTicks, CallbackInfo info) {
        GameVoice.drawMenu(true, mouseX, mouseY);
    }
}
