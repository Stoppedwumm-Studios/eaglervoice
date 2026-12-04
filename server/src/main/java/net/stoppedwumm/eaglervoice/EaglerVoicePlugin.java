package net.stoppedwumm.eaglervoice;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.PluginMessageListener;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

public final class EaglerVoicePlugin extends JavaPlugin implements Listener, PluginMessageListener {
    private VoiceRoom room;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        List<String> servers = getConfig().getStringList("ice-servers");
        if (servers.size() > 31 || servers.stream().anyMatch(server ->
                server.getBytes(StandardCharsets.UTF_8).length > 512)) {
            getLogger().severe("Configure at most 31 ICE servers of at most 512 bytes each.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        room = new VoiceRoom(servers.toArray(new String[0]), System::nanoTime);
        for (String channel : new String[]{Wire.EAGLER, Wire.JAVA}) {
            getServer().getMessenger().registerIncomingPluginChannel(this, channel, this);
            getServer().getMessenger().registerOutgoingPluginChannel(this, channel);
        }
        getServer().getPluginManager().registerEvents(this, this);
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] packet) {
        if (!player.isOnline() || !player.hasPermission("eaglervoice.use")) {
            return;
        }
        try {
            room.receive(player.getUniqueId(), player.getName(), channel, packet,
                    response -> player.sendPluginMessage(this, channel, response));
        } catch (IOException ignored) {
            // Invalid packets are discarded without interrupting gameplay.
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        room.remove(event.getPlayer().getUniqueId());
    }
}
