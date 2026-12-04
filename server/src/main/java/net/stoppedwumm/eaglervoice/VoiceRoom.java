package net.stoppedwumm.eaglervoice;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

final class VoiceRoom {
    private static final long REQUEST_LIFETIME = 10_000_000_000L;
    private static final long RATE_WINDOW = 1_000_000_000L;
    private static final int PACKETS_PER_SECOND = 128;

    private final Map<UUID, Member> members = new LinkedHashMap<>();
    private final LongSupplier now;
    private final String[] iceServers;
    private int joinedCount;

    VoiceRoom(String[] iceServers, LongSupplier now) {
        this.iceServers = iceServers;
        this.now = now;
    }

    void receive(UUID id, String name, String channel, byte[] packet, Consumer<byte[]> send) throws IOException {
        DataInputStream input = Wire.decode(packet);
        int type = input.readUnsignedByte();
        Member member = members.get(id);
        if (member != null && (!member.channel.equals(channel) || !member.allow(now.getAsLong()))) {
            return;
        }
        if (type == Wire.HELLO && (member == null || channel.equals(Wire.JAVA))) {
            int versions = input.readUnsignedByte();
            boolean supported = false;
            for (int i = 0; i < versions; i++) {
                supported |= input.readUnsignedByte() == 1;
            }
            Wire.end(input);
            if (supported) {
                if (member == null) {
                    members.put(id, new Member(id, name, channel, send));
                }
                send.accept(Wire.handshake(true, iceServers));
            }
            return;
        }
        if (member == null) {
            return;
        }
        if (type == Wire.PING && channel.equals(Wire.JAVA)) {
            Wire.end(input);
            member.send.accept(Wire.encode(Wire.PING, out -> out.writeBoolean(member.joined)));
            return;
        }

        if (type == Wire.JOIN || type == Wire.LEAVE) {
            Wire.end(input);
            if (type == Wire.JOIN) {
                if (!member.joined && joinedCount < Wire.ROOM_SIZE) {
                    member.joined = true;
                    joinedCount++;
                    broadcastRoster();
                } else if (!member.joined) {
                    member.send.accept(Wire.encode(Wire.ALLOWED, out -> out.writeBoolean(false)));
                }
            } else {
                leave(member);
            }
            return;
        }
        if (!member.joined || type < Wire.REQUEST || type > Wire.ICE) {
            return;
        }
        UUID targetId = Wire.uuid(input);
        byte[] data = type == Wire.SDP || type == Wire.ICE ? Wire.blob(input, Wire.MAX_SIGNAL) : null;
        Wire.end(input);

        Member target = members.get(targetId);
        if (target == null || !target.joined || target == member) {
            return;
        }
        switch (type) {
            case Wire.REQUEST:
                request(member, target);
                break;
            case Wire.DROP:
                disconnect(member, target);
                break;
            case Wire.SDP:
            case Wire.ICE:
                if (member.peers.contains(target.id)) {
                    target.send.accept(Wire.signal(type == Wire.SDP ? Wire.PEER_SDP : Wire.PEER_ICE, id, data));
                }
                break;
            default:
                break;
        }
    }

    private void request(Member member, Member target) {
        if (member.peers.contains(target.id)) {
            return;
        }
        long time = now.getAsLong();
        Long pending = target.requests.remove(member.id);
        if (pending == null || time - pending >= REQUEST_LIFETIME) {
            member.requests.put(target.id, time);
            return;
        }
        member.requests.remove(target.id);
        member.peers.add(target.id);
        target.peers.add(member.id);
        // Deliver the answerer's connect packet before allowing the offerer to send SDP.
        target.send.accept(connect(member.id, false));
        member.send.accept(connect(target.id, true));
    }

    private byte[] connect(UUID peer, boolean offer) {
        return Wire.encode(Wire.CONNECT_PEER, out -> {
            Wire.uuid(out, peer);
            out.writeBoolean(offer);
        });
    }

    private void disconnect(Member member, Member target) {
        member.requests.remove(target.id);
        target.requests.remove(member.id);
        if (member.peers.remove(target.id)) {
            target.peers.remove(member.id);
            target.send.accept(Wire.peer(Wire.DISCONNECT_PEER, member.id));
        }
    }

    private void leave(Member member) {
        if (!member.joined) {
            return;
        }
        member.joined = false;
        joinedCount--;
        for (Member other : members.values()) {
            if (other != member) {
                disconnect(member, other);
            }
        }
        broadcastRoster();
    }

    void remove(UUID id) {
        Member member = members.remove(id);
        if (member != null) {
            leave(member);
        }
    }

    private void broadcastRoster() {
        if (joinedCount == 0) {
            return;
        }
        byte[] roster = Wire.encode(Wire.ROSTER, out -> {
            out.writeInt(joinedCount);
            for (Member member : members.values()) {
                if (member.joined) {
                    Wire.uuid(out, member.id);
                }
            }
            for (Member member : members.values()) {
                if (member.joined) {
                    byte[] name = member.name.getBytes(StandardCharsets.US_ASCII);
                    out.writeByte(name.length);
                    out.write(name);
                }
            }
        });
        for (Member member : members.values()) {
            if (member.joined) {
                member.send.accept(roster);
            }
        }
    }

    private static final class Member {
        final UUID id;
        final String name;
        final String channel;
        final Consumer<byte[]> send;
        final Map<UUID, Long> requests = new HashMap<>();
        final Set<UUID> peers = new HashSet<>();
        boolean joined;
        long rateWindow;
        int packetCount;

        Member(UUID id, String name, String channel, Consumer<byte[]> send) {
            this.id = id;
            this.name = name;
            this.channel = channel;
            this.send = send;
        }

        boolean allow(long now) {
            if (packetCount == 0 || now - rateWindow >= RATE_WINDOW) {
                rateWindow = now;
                packetCount = 0;
            }
            if (packetCount >= PACKETS_PER_SECOND) {
                return false;
            }
            packetCount++;
            return true;
        }
    }
}
