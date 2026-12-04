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

    private static MinecraftAccess game;
    private static volatile Connection active;
    private static boolean disabled;
    private static boolean toggleDown;
    private static boolean talkDown;

    private GameVoice() {}

    public static void tick(boolean fabric) {
        if (disabled) {
            return;
        }
        try {
            if (game == null) {
                game = new MinecraftAccess(fabric);
            }
            Channel channel = game.connection();
            Connection connection = active;
            if (connection != null && connection.channel != channel) {
                active = null;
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

            boolean focused = active != null && Keyboard.isCreated() && Display.isActive() && game.gameFocused();
            boolean toggle = focused && Keyboard.isKeyDown(Keyboard.KEY_F8);
            boolean talk = focused && Keyboard.isKeyDown(Keyboard.KEY_V);
            if (active != null) {
                Connection current = active;
                if (toggle && !toggleDown) {
                    WORKER.execute(current.session::toggle);
                }
                if (talk != talkDown) {
                    WORKER.execute(() -> current.session.microphone(talk));
                }
                String message;
                while ((message = current.status.poll()) != null) {
                    game.chat(message);
                }
            }
            toggleDown = toggle;
            talkDown = talk;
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
