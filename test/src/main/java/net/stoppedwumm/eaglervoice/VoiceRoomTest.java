package net.stoppedwumm.eaglervoice;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public final class VoiceRoomTest {
    private static final UUID BROWSER = new UUID(0, 1);
    private static final UUID JAVA_CLIENT = new UUID(0, 2);

    public static void main(String[] args) throws IOException {
        AtomicLong clock = new AtomicLong();
        VoiceRoom room = new VoiceRoom(new String[]{"stun:127.0.0.1:3478"}, clock::get);
        List<byte[]> eagler = new ArrayList<>();
        List<byte[]> java = new ArrayList<>();

        room.receive(BROWSER, "Browser", Wire.EAGLER, new byte[]{0, 1, 1}, eagler::add);
        room.receive(JAVA_CLIENT, "JavaClient", Wire.JAVA, new byte[]{0, 1, 1}, java::add);
        DataInputStream hello = Wire.decode(eagler.remove(0));
        check(hello.readUnsignedByte() == 1 && hello.readUnsignedByte() == 1
                && hello.readUnsignedByte() == 193, "RPC handshake flags");
        check(Arrays.equals(eaglerHandshakeIce(), Wire.blob(hello, 512)), "STUN address");
        Wire.end(hello);
        check(java.remove(0)[0] == 1, "Java handshake");

        room.receive(BROWSER, "Browser", Wire.EAGLER, new byte[]{1}, eagler::add);
        check(eagler.remove(0)[0] == 2, "one-player roster");
        room.receive(JAVA_CLIENT, "JavaClient", Wire.JAVA, new byte[]{1}, java::add);
        DataInputStream roster = Wire.decode(eagler.remove(0));
        check(roster.readUnsignedByte() == 2 && roster.readInt() == 2, "shared roster count");
        check(Wire.uuid(roster).equals(BROWSER) && Wire.uuid(roster).equals(JAVA_CLIENT), "authenticated roster IDs");
        check(java.remove(0)[0] == 2, "Java client receives shared roster");

        room.receive(BROWSER, "Browser", Wire.JAVA, Wire.peer(Wire.REQUEST, JAVA_CLIENT), eagler::add);
        room.receive(JAVA_CLIENT, "JavaClient", Wire.JAVA, Wire.peer(Wire.REQUEST, BROWSER), java::add);
        check(eagler.isEmpty() && java.isEmpty(), "wrong channel must not create consent");

        byte[] sdp = {4, 3, 2, 1};
        room.receive(JAVA_CLIENT, "JavaClient", Wire.JAVA, Wire.signal(Wire.SDP, BROWSER, sdp), java::add);
        check(eagler.isEmpty(), "unpaired media signaling must not be forwarded");

        clock.addAndGet(TimeUnit.SECONDS.toNanos(11));
        room.receive(BROWSER, "Browser", Wire.EAGLER, Wire.peer(Wire.REQUEST, JAVA_CLIENT), eagler::add);
        check(eagler.isEmpty() && java.isEmpty(), "expired request must not connect");
        room.receive(JAVA_CLIENT, "JavaClient", Wire.JAVA, Wire.peer(Wire.REQUEST, BROWSER), java::add);
        checkConnect(eagler.remove(0), JAVA_CLIENT, false);
        checkConnect(java.remove(0), BROWSER, true);

        room.receive(JAVA_CLIENT, "JavaClient", Wire.JAVA, Wire.signal(Wire.SDP, BROWSER, sdp), java::add);
        check(Arrays.equals(eagler.remove(0), Wire.signal(Wire.PEER_SDP, JAVA_CLIENT, sdp)), "SDP relay");
        room.receive(BROWSER, "Browser", Wire.EAGLER, Wire.signal(Wire.ICE, JAVA_CLIENT, sdp), eagler::add);
        check(Arrays.equals(java.remove(0), Wire.signal(Wire.PEER_ICE, BROWSER, sdp)), "ICE relay");
        room.receive(JAVA_CLIENT, "JavaClient", Wire.JAVA, new byte[]{Wire.PING}, java::add);
        check(Arrays.equals(java.remove(0), new byte[]{Wire.PING, 1}), "active Java heartbeat");

        room.remove(JAVA_CLIENT);
        check(Arrays.equals(eagler.remove(0), Wire.peer(Wire.DISCONNECT_PEER, JAVA_CLIENT)), "disconnect relay");
        check(eagler.remove(0)[0] == Wire.ROSTER, "roster after disconnect");
        room.receive(BROWSER, "Browser", Wire.EAGLER, Wire.signal(Wire.SDP, JAVA_CLIENT, sdp), eagler::add);
        check(eagler.isEmpty() && java.isEmpty(), "no stale peer after disconnect");
        System.out.println("Voice signaling tests passed");
    }

    private static byte[] eaglerHandshakeIce() {
        return "stun:127.0.0.1:3478".getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static void checkConnect(byte[] bytes, UUID peer, boolean offer) throws IOException {
        DataInputStream input = Wire.decode(bytes);
        check(input.readUnsignedByte() == Wire.CONNECT_PEER && Wire.uuid(input).equals(peer)
                && input.readBoolean() == offer, "exactly one offerer");
        Wire.end(input);
    }

    private static void check(boolean passed, String label) {
        if (!passed) {
            throw new AssertionError(label);
        }
    }
}
