package net.stoppedwumm.eaglervoice;

import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.Display;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class GameVoice {
    private static final Logger LOG = Logger.getLogger("EaglerVoice");
    private static final String HANDLER = "eaglervoice";
    private static final ScheduledExecutorService WORKER = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "EaglerVoice signaling");
        thread.setDaemon(true);
        return thread;
    });

    private static final TalkControl microphone = new TalkControl();

    private static MinecraftAccess game;
    private static VoiceSettings settings;
    private static VoiceMenu menu;
    private static boolean menuDisabled;
    private static volatile Connection active;
    private static boolean disabled;
    private static boolean toggleDown;
    private static boolean transmitting;

    private GameVoice() {}

    public static void tick(boolean fabric) {
        if (disabled) {
            return;
        }
        try {
            if (game == null) {
                game = new MinecraftAccess(fabric);
                settings = new VoiceSettings(game.settingsFile());
            }
            Channel channel = game.connection();
            Connection connection = active;
            if (connection != null && connection.channel != channel) {
                active = null;
                microphone.update(settings.mode(), Keyboard.isCreated() && Keyboard.isKeyDown(Keyboard.KEY_V), false);
                transmitting = false;
                if (connection.channel.pipeline().get(HANDLER) == connection) {
                    connection.channel.eventLoop().execute(() -> {
                        if (connection.channel.pipeline().get(HANDLER) == connection) {
                            connection.channel.pipeline().remove(connection);
                        }
                    });
                }
                WORKER.execute(() -> connection.session.leave(false));
            }
            if (channel != null && active == null) {
                Connection next = new Connection(channel);
                channel.pipeline().addBefore("packet_handler", HANDLER, next);
                active = next;
            }

            Connection current = active;
            boolean keyboardReady = Keyboard.isCreated();
            boolean focused = current != null && keyboardReady && Display.isActive() && game.gameFocused();
            boolean toggle = keyboardReady && Keyboard.isKeyDown(Keyboard.KEY_F8);
            boolean switching = focused && toggle && !toggleDown;
            boolean talk = microphone.update(settings.mode(), keyboardReady && Keyboard.isKeyDown(Keyboard.KEY_V),
                    focused && !switching && current.session.view().state == VoiceSession.State.CONNECTED);
            if (current != null) {
                if (switching) {
                    WORKER.execute(current.session::toggle);
                }
                if (talk != transmitting) {
                    WORKER.execute(() -> current.session.microphone(talk));
                }
                String message;
                while ((message = current.status.poll()) != null) {
                    game.chat(message);
                }
            }
            toggleDown = toggle;
            transmitting = talk;
        } catch (ReflectiveOperationException | RuntimeException e) {
            disabled = true;
            Connection connection = active;
            active = null;
            if (connection != null) {
                WORKER.execute(() -> connection.session.leave(false));
            }
            LOG.log(Level.WARNING, "EaglerVoice could not initialize its Minecraft connection", e);
        }
    }

    public static void drawMenu(boolean fabric, int mouseX, int mouseY) {
        if (game == null || disabled || menuDisabled) {
            return;
        }
        try {
            Connection current = active;
            menu(fabric).draw(mouseX, mouseY, current == null ? VoiceSession.View.OFFLINE : current.session.view(),
                    settings.mode());
        } catch (ReflectiveOperationException | RuntimeException e) {
            disableMenu(e);
        }
    }

    public static void drawHud(boolean fabric) {
        if (!transmitting || game == null || disabled || menuDisabled) {
            return;
        }
        try {
            menu(fabric).drawLiveMic();
        } catch (ReflectiveOperationException | RuntimeException e) {
            disableMenu(e);
        }
    }

    private static VoiceMenu menu(boolean fabric) throws ReflectiveOperationException {
        if (menu == null) {
            menu = new VoiceMenu(game, fabric);
        }
        return menu;
    }

    public static boolean menuClick() {
        if (menu == null || disabled || menuDisabled) {
            return false;
        }
        try {
            VoiceMenu.Action action = menu.click();
            if (action == null) {
                return false;
            }
            switch (action) {
                case HOLD:
                    settings.setMode(TalkControl.Mode.HOLD);
                    break;
                case TOGGLE:
                    settings.setMode(TalkControl.Mode.TOGGLE);
                    break;
                case OFF:
                case GLOBAL:
                    Connection current = active;
                    if (current != null) {
                        WORKER.execute(() -> current.session.setEnabled(action == VoiceMenu.Action.GLOBAL));
                    }
                    break;
                default:
                    break;
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            disableMenu(e);
            return false;
        }
    }

    private static void disableMenu(Exception error) {
        menuDisabled = true;
        LOG.log(Level.WARNING, "Could not open the EaglerVoice pause menu controls", error);
    }

    private static final class Connection extends ChannelInboundHandlerAdapter {
        final Channel channel;
        final ConcurrentLinkedQueue<String> status = new ConcurrentLinkedQueue<>();
        final VoiceSession session;

        Connection(Channel channel) {
            this.channel = channel;
            session = new VoiceSession(WORKER, this::send, status::add);
        }

        private void send(byte[] payload) {
            if (active != this || !channel.isActive()) {
                return;
            }
            try {
                if (payload[0] == Wire.HELLO) {
                    channel.write(game.packet("REGISTER", Wire.JAVA.getBytes(StandardCharsets.US_ASCII)));
                }
                channel.writeAndFlush(game.packet(Wire.JAVA, payload));
            } catch (ReflectiveOperationException | RuntimeException e) {
                LOG.log(Level.WARNING, "Could not send EaglerVoice signaling", e);
            }
        }

        @Override
        public void channelRead(ChannelHandlerContext context, Object packet) throws Exception {
            if (!game.isVoicePayload(packet)) {
                context.fireChannelRead(packet);
                return;
            }
            ByteBuf buffer = game.payload(packet);
            try {
                if (active == this && buffer.readableBytes() <= Wire.MAX_PACKET) {
                    byte[] data = new byte[buffer.readableBytes()];
                    buffer.getBytes(buffer.readerIndex(), data);
                    WORKER.execute(() -> {
                        if (active == this) {
                            session.receive(data);
                        }
                    });
                }
            } finally {
                buffer.release();
            }
        }

        @Override
        public void channelInactive(ChannelHandlerContext context) {
            WORKER.execute(() -> session.leave(false));
            context.fireChannelInactive();
        }
    }
}
