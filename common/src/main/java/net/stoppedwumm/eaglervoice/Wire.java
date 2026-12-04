package net.stoppedwumm.eaglervoice;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

final class Wire {
    static final String EAGLER = "EAG|1.8-Voice-RPC";
    static final String JAVA = "EaglerVoice";
    static final int ROOM_SIZE = 16;
    static final int MAX_SIGNAL = 16384;
    static final int MAX_PACKET = MAX_SIGNAL + 19;

    static final int HELLO = 0;
    static final int JOIN = 1;
    static final int REQUEST = 2;
    static final int LEAVE = 3;
    static final int DROP = 4;
    static final int SDP = 5;
    static final int ICE = 6;
    static final int PING = 8;

    static final int ALLOWED = 1;
    static final int ROSTER = 2;
    static final int CONNECT_PEER = 4;
    static final int DISCONNECT_PEER = 5;
    static final int PEER_SDP = 6;
    static final int PEER_ICE = 7;

    private Wire() {}

    interface Payload {
        void write(DataOutputStream output) throws IOException;
    }

    static byte[] encode(int type, Payload payload) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream output = new DataOutputStream(bytes);
            output.writeByte(type);
            payload.write(output);
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static DataInputStream decode(byte[] packet) throws IOException {
        if (packet.length == 0 || packet.length > MAX_PACKET) {
            throw new IOException("Invalid voice packet length");
        }
        return new DataInputStream(new ByteArrayInputStream(packet));
    }

    static void end(DataInputStream input) throws IOException {
        if (input.available() != 0) {
            throw new IOException("Unexpected trailing voice data");
        }
    }

    static void uuid(DataOutputStream output, UUID id) throws IOException {
        output.writeLong(id.getMostSignificantBits());
        output.writeLong(id.getLeastSignificantBits());
    }

    static UUID uuid(DataInputStream input) throws IOException {
        return new UUID(input.readLong(), input.readLong());
    }

    static byte[] blob(DataInputStream input, int limit) throws IOException {
        int length = input.readUnsignedShort();
        if (length > limit) {
            throw new IOException("Voice field exceeds its size limit");
        }
        byte[] bytes = new byte[length];
        input.readFully(bytes);
        return bytes;
    }

    static void blob(DataOutputStream output, byte[] bytes) throws IOException {
        output.writeShort(bytes.length);
        output.write(bytes);
    }

    static byte[] peer(int type, UUID peer) {
        return encode(type, out -> uuid(out, peer));
    }

    static byte[] signal(int type, UUID peer, byte[] data) {
        return encode(type, out -> {
            uuid(out, peer);
            blob(out, data);
        });
    }

    static byte[] handshake(boolean enabled, String[] iceServers) {
        return encode(ALLOWED, out -> {
            out.writeByte(1);
            // The backend owns ICE config for both client types, including an empty list.
            out.writeByte((enabled ? 128 : 0) | 64 | iceServers.length);
            for (String server : iceServers) {
                blob(out, server.getBytes(StandardCharsets.UTF_8));
            }
        });
    }
}
