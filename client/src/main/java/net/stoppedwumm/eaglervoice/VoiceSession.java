package net.stoppedwumm.eaglervoice;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

final class VoiceSession {
    enum State {
        OFF(false, "Not Connected", 0xBB9999),
        CONNECTING(true, "Connecting...", 0xFFDD77),
        CONNECTED(true, "Connected - Global", 0x66DD66),
        UNAVAILABLE(false, "Voice Unavailable", 0xFF7777);

        final boolean enabled;
        final String label;
        final int color;

        State(boolean enabled, String label, int color) {
            this.enabled = enabled;
            this.label = label;
            this.color = color;
        }
    }

    static final class View {
        static final View OFFLINE = new View(State.OFF, Collections.emptyList());

        final State state;
        final List<String> listeners;

        View(State state, List<String> listeners) {
            this.state = state;
            this.listeners = listeners;
        }
    }

    private static final Logger LOG = Logger.getLogger("EaglerVoice");
    private static final byte[] HELLO = {Wire.HELLO, 1, 1};
    private final Set<UUID> roster = new HashSet<>();
    private final ScheduledExecutorService worker;
    private final Consumer<byte[]> send;
    private final Consumer<String> status;
    private WebRtcVoice voice;
    private boolean waiting;
    private volatile View view = View.OFFLINE;
    private int attempt;
    private long pong;

    VoiceSession(ScheduledExecutorService worker, Consumer<byte[]> send, Consumer<String> status) {
        this.worker = worker;
        this.send = send;
        this.status = status;
    }

    View view() {
        return view;
    }

    private void state(State state) {
        view = new View(state, Collections.emptyList());
    }

    void toggle() {
        setEnabled(!view.state.enabled);
    }

    void setEnabled(boolean enabled) {
        if (!enabled) {
            if (view.state == State.OFF) {
                return;
            }
            leave(true);
            status.accept("Voice off.");
            return;
        }
        if (view.state.enabled) {
            return;
        }
        waiting = true;
        state(State.CONNECTING);
        int request = ++attempt;
        send.accept(HELLO);
        worker.schedule(() -> {
            if (attempt == request && waiting) {
                waiting = false;
                state(State.UNAVAILABLE);
                status.accept("This server did not respond to EaglerVoice.");
            }
        }, 4, TimeUnit.SECONDS);
    }

    void microphone(boolean pressed) {
        if (voice != null && (!pressed || view.state == State.CONNECTED)) {
            voice.microphone(pressed);
        }
    }

    void leave(boolean notifyServer) {
        attempt++;
        waiting = false;
        view = View.OFFLINE;
        roster.clear();
        if (voice != null) {
            if (notifyServer) {
                send.accept(new byte[]{Wire.LEAVE});
            }
            WebRtcVoice closing = voice;
            voice = null;
            closing.close();
        }
    }

    void receive(byte[] packet) {
        try {
            read(Wire.decode(packet));
        } catch (IOException ignored) {
            // Voice traffic is optional and malformed messages must not interrupt gameplay.
        }
    }

    private void read(DataInputStream input) throws IOException {
        int type = input.readUnsignedByte();
        if (type == Wire.ALLOWED) {
            if (waiting) {
                start(input);
            } else if (voice != null && input.available() == 1 && !input.readBoolean()) {
                status.accept("Voice is unavailable or the room is full.");
                leave(false);
                state(State.UNAVAILABLE);
            }
            return;
        }
        if (voice == null) {
            return;
        }
        switch (type) {
            case Wire.ROSTER:
                readRoster(input);
                break;
            case Wire.CONNECT_PEER:
                UUID peer = Wire.uuid(input);
                boolean offer = input.readBoolean();
                Wire.end(input);
                if (roster.contains(peer)) {
                    voice.connect(peer, offer);
                }
                break;
            case Wire.DISCONNECT_PEER:
                UUID disconnected = Wire.uuid(input);
                Wire.end(input);
                voice.drop(disconnected);
                break;
            case Wire.PEER_SDP:
            case Wire.PEER_ICE:
                UUID id = Wire.uuid(input);
                String json = new String(Wire.blob(input, Wire.MAX_SIGNAL), StandardCharsets.UTF_8);
                Wire.end(input);
                if (type == Wire.PEER_SDP) {
                    voice.description(id, json);
                } else {
                    voice.candidate(id, json);
                }
                break;
            case Wire.PING:
                boolean active = input.readBoolean();
                Wire.end(input);
                if (active) {
                    pong = System.nanoTime();
                } else {
                    leave(false);
                    status.accept("Voice ended. Press F8 to rejoin.");
                }
                break;
            default:
                break;
        }
    }

    private void start(DataInputStream input) throws IOException {
        if (input.readUnsignedByte() != 1) {
            throw new IOException("Unknown EaglerVoice version");
        }
        int flags = input.readUnsignedByte();
        String[] iceServers = new String[flags & 63];
        for (int i = 0; i < iceServers.length; i++) {
            iceServers[i] = new String(Wire.blob(input, 512), StandardCharsets.UTF_8);
        }
        Wire.end(input);
        waiting = false;
        if ((flags & 128) == 0) {
            state(State.UNAVAILABLE);
            status.accept("Voice is unavailable on this server.");
            return;
        }
        try {
            voice = new WebRtcVoice(iceServers, worker, send);
        } catch (RuntimeException | LinkageError e) {
            LOG.log(Level.WARNING, "Could not initialize native WebRTC", e);
            state(State.UNAVAILABLE);
            status.accept("Could not start WebRTC. Check the game log.");
            return;
        }
        pong = System.nanoTime();
        send.accept(new byte[]{Wire.JOIN});
        scheduleRequests(attempt);
    }

    private void readRoster(DataInputStream input) throws IOException {
        int count = input.readInt();
        if (count < 1 || count > Wire.ROOM_SIZE) {
            throw new IOException("Invalid voice roster size");
        }
        Set<UUID> next = new HashSet<>();
        for (int i = 0; i < count; i++) {
            next.add(Wire.uuid(input));
        }
        List<String> listeners = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int length = input.readUnsignedByte();
            if (length > 16) {
                throw new IOException("Invalid player name");
            }
            byte[] name = new byte[length];
            input.readFully(name);
            listeners.add(new String(name, StandardCharsets.US_ASCII));
        }
        Wire.end(input);
        for (UUID id : new ArrayList<>(roster)) {
            if (!next.contains(id)) {
                voice.drop(id);
            }
        }
        if (view.state != State.CONNECTED) {
            status.accept("Voice on. Use V to talk. Change the microphone mode in the pause menu.");
        }
        view = new View(State.CONNECTED, Collections.unmodifiableList(listeners));
        for (UUID id : next) {
            if (!roster.contains(id)) {
                send.accept(Wire.peer(Wire.REQUEST, id));
            }
        }
        roster.clear();
        roster.addAll(next);
    }

    private void scheduleRequests(int request) {
        worker.schedule(() -> {
            if (attempt != request || voice == null) {
                return;
            }
            if (System.nanoTime() - pong >= TimeUnit.SECONDS.toNanos(12)) {
                leave(true);
                status.accept("Voice connection lost. Press F8 to rejoin.");
                return;
            }
            send.accept(new byte[]{Wire.PING});
            for (UUID id : roster) {
                if (!voice.hasPeer(id)) {
                    send.accept(Wire.peer(Wire.REQUEST, id));
                }
            }
            scheduleRequests(request);
        }, 4, TimeUnit.SECONDS);
    }
}
