package net.stoppedwumm.eaglervoice.mixin;

import net.stoppedwumm.eaglervoice.GameVoice;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.class_388", remap = false)
public abstract class ScreenMouseMixin {
    @Inject(method = "method_1035()V", at = @At("HEAD"), cancellable = true, remap = false)
    private void eaglervoice$click(CallbackInfo info) {
        if (GameVoice.menuClick()) {
            info.cancel();
        }
    }
}
