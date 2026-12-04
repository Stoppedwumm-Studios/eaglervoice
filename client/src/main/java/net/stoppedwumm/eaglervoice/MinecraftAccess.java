package net.stoppedwumm.eaglervoice;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;

/** Minecraft 1.8.8 names in Legacy Fabric intermediary and Forge's runtime namespaces. */
final class MinecraftAccess {
    private final Object minecraft;
    private final Method netHandler;
    private final Method networkManager;
    private final Field channel;
    private final Field screen;
    private final Field gameDirectory;
    private final Field inGameFocus;
    private final Field player;
    private final Method addChat;
    private final Constructor<?> chatText;
    private final Class<?> serverPayload;
    private final Method payloadChannel;
    private final Method payloadData;
    private final Constructor<?> packetBuffer;
    private final Constructor<?> clientPayload;

    MinecraftAccess(boolean fabric) throws ReflectiveOperationException {
        Class<?> mc = gameClass(fabric, "class_1600", "net.minecraft.client.Minecraft", "ave");
        Class<?> handler = gameClass(fabric, "class_1845", "net.minecraft.client.network.NetHandlerPlayClient", "bcy");
        Class<?> manager = gameClass(fabric, "class_1957", "net.minecraft.network.NetworkManager", "ek");
        Class<?> buffer = gameClass(fabric, "class_1967", "net.minecraft.network.PacketBuffer", "em");
        Class<?> text = gameClass(fabric, "class_1989", "net.minecraft.util.ChatComponentText", "fa");
        Class<?> component = gameClass(fabric, "class_1982", "net.minecraft.util.IChatComponent", "eu");
        serverPayload = gameClass(fabric, "class_2015", "net.minecraft.network.play.server.S3FPacketCustomPayload", "gg");
        Class<?> outgoing = gameClass(fabric, "class_663", "net.minecraft.network.play.client.C17PacketCustomPayload", "im");

        minecraft = method(mc, fabric, "method_2965", "getMinecraft", "func_71410_x", "A").invoke(null);
        netHandler = method(mc, fabric, "method_2960", "getNetHandler", "func_147114_u", "u");
        networkManager = method(handler, fabric, "method_6841", "getNetworkManager", "func_147298_b", "a");
        channel = field(manager, fabric, "field_8430", "channel", "field_150746_k", "k");
        gameDirectory = field(mc, fabric, "field_3762", "mcDataDir", "field_71412_D", "v");
        screen = field(mc, fabric, "field_3816", "currentScreen", "field_71462_r", "m");
        inGameFocus = field(mc, fabric, "field_3765", "inGameHasFocus", "field_71415_G", "w");
        player = field(mc, fabric, "field_10310", "thePlayer", "field_71439_g", "h");
        addChat = method(player.getType(), fabric, "method_5505", "addChatMessage", "func_145747_a", "a", component);
        chatText = text.getConstructor(String.class);
        payloadChannel = method(serverPayload, fabric, "method_7733", "getChannelName", "func_149169_c", "a");
        payloadData = method(serverPayload, fabric, "method_7734", "getBufferData", "func_180735_b", "b");
        packetBuffer = buffer.getConstructor(ByteBuf.class);
        clientPayload = outgoing.getConstructor(String.class, buffer);
    }

    Channel connection() throws ReflectiveOperationException {
        Object handler = netHandler.invoke(minecraft);
        if (handler == null) {
            return null;
        }
        Channel connection = (Channel) channel.get(networkManager.invoke(handler));
        return connection != null && connection.isActive() && connection.remoteAddress() instanceof java.net.InetSocketAddress
                ? connection : null;
    }

    Object minecraft() {
        return minecraft;
    }

    Object screen() throws IllegalAccessException {
        return screen.get(minecraft);
    }

    Path settingsFile() throws IllegalAccessException {
        return ((File) gameDirectory.get(minecraft)).toPath().resolve("config").resolve("eaglervoice.properties");
    }

    boolean gameFocused() throws IllegalAccessException {
        return player.get(minecraft) != null && screen.get(minecraft) == null && inGameFocus.getBoolean(minecraft);
    }

    void chat(String message) throws ReflectiveOperationException {
        Object playerEntity = player.get(minecraft);
        if (playerEntity != null) {
            addChat.invoke(playerEntity, chatText.newInstance("[EaglerVoice] " + message));
        }
    }

    boolean isVoicePayload(Object packet) throws ReflectiveOperationException {
        return serverPayload.isInstance(packet) && Wire.JAVA.equals(payloadChannel.invoke(packet));
    }

    ByteBuf payload(Object packet) throws ReflectiveOperationException {
        return (ByteBuf) payloadData.invoke(packet);
    }

    Object packet(String target, byte[] bytes) throws ReflectiveOperationException {
        ByteBuf buffer = Unpooled.wrappedBuffer(bytes);
        try {
            return clientPayload.newInstance(target, packetBuffer.newInstance(buffer));
        } catch (ReflectiveOperationException | RuntimeException e) {
            buffer.release();
            throw e;
        }
    }

    static Class<?> gameClass(boolean fabric, String intermediary, String mcp, String official)
            throws ClassNotFoundException {
        if (fabric) {
            return Class.forName("net.minecraft." + intermediary);
        }
        try {
            return Class.forName(mcp);
        } catch (ClassNotFoundException ignored) {
            return Class.forName(official);
        }
    }

    static Field field(Class<?> owner, boolean fabric, String intermediary, String mcp, String srg, String official)
            throws NoSuchFieldException {
        for (String name : fabric ? new String[]{intermediary} : new String[]{mcp, srg, official}) {
            try {
                Field field = owner.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
                // Try the next Forge namespace.
            }
        }
        throw new NoSuchFieldException(owner.getName() + "." + (fabric ? intermediary : mcp));
    }

    static Method method(Class<?> owner, boolean fabric, String intermediary, String mcp, String srg,
                                 String official, Class<?>... parameters) throws NoSuchMethodException {
        for (String name : fabric ? new String[]{intermediary} : new String[]{mcp, srg, official}) {
            try {
                return owner.getMethod(name, parameters);
            } catch (NoSuchMethodException ignored) {
                // Try the next Forge namespace.
            }
        }
        throw new NoSuchMethodException(owner.getName() + "." + (fabric ? intermediary : mcp));
    }
}
