package net.stoppedwumm.eaglervoice;

import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

@Mod(modid = "eaglervoice", name = "EaglerVoice", version = "0.1.0", clientSideOnly = true,
        acceptedMinecraftVersions = "[1.8.8]", acceptableRemoteVersions = "*")
public final class EaglerVoiceForge {
    @Mod.EventHandler
    public void initialize(FMLInitializationEvent event) {
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void drawPauseMenu(GuiScreenEvent.DrawScreenEvent.Post event) {
        GameVoice.drawMenu(false, event.mouseX, event.mouseY);
    }

    @SubscribeEvent
    public void drawMicrophone(RenderGameOverlayEvent.Post event) {
        if (event.type == RenderGameOverlayEvent.ElementType.ALL) {
            GameVoice.drawHud(false);
        }
    }

    @SubscribeEvent
    public void pauseMenuClick(GuiScreenEvent.MouseInputEvent.Pre event) {
        if (GameVoice.menuClick()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void clientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            GameVoice.tick(false);
        }
    }
}
