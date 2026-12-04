package net.stoppedwumm.eaglervoice;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.onvoid.webrtc.CreateSessionDescriptionObserver;
import dev.onvoid.webrtc.PeerConnectionFactory;
import dev.onvoid.webrtc.PeerConnectionObserver;
import dev.onvoid.webrtc.RTCAnswerOptions;
import dev.onvoid.webrtc.RTCConfiguration;
import dev.onvoid.webrtc.RTCIceCandidate;
import dev.onvoid.webrtc.RTCIceServer;
import dev.onvoid.webrtc.RTCOfferOptions;
import dev.onvoid.webrtc.RTCRtpSender;
import dev.onvoid.webrtc.RTCPeerConnection;
import dev.onvoid.webrtc.RTCPeerConnectionState;
import dev.onvoid.webrtc.RTCSdpType;
import dev.onvoid.webrtc.RTCSessionDescription;
import dev.onvoid.webrtc.SetSessionDescriptionObserver;
import dev.onvoid.webrtc.media.audio.AudioDeviceModule;
import dev.onvoid.webrtc.media.audio.AudioOptions;
import dev.onvoid.webrtc.media.audio.AudioTrack;
import dev.onvoid.webrtc.media.audio.AudioTrackSource;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

final class WebRtcVoice implements AutoCloseable {
    private static final int CANDIDATE_LIMIT = 64;

    private final Map<UUID, Peer> peers = new HashMap<>();
    private final RTCConfiguration config = new RTCConfiguration();
    private final Executor worker;
    private final Consumer<byte[]> send;
    private final AudioDeviceModule audioDevice;
    private final PeerConnectionFactory factory;
    private final AudioTrackSource source;
    private final AudioTrack track;

    WebRtcVoice(String[] iceServers, Executor worker, Consumer<byte[]> send) {
        this.worker = worker;
        this.send = send;
        for (String entry : iceServers) {
            String[] parts = entry.split(";", -1);
            if (parts.length == 1 || parts.length == 3) {
                RTCIceServer server = new RTCIceServer();
                server.urls.add(parts[0]);
                if (parts.length == 3) {
                    server.username = parts[1];
                    server.password = parts[2];
                }
                config.iceServers.add(server);
            }
        }

        AudioDeviceModule openedDevice = null;
        PeerConnectionFactory openedFactory = null;
        AudioTrackSource openedSource = null;
        AudioTrack openedTrack = null;
        try {
            // Initialize the audio device separately so unavailable hardware produces a Java error
            // instead of reaching libwebrtc's fatal default-device initialization check.
            openedDevice = new AudioDeviceModule();
            openedFactory = new PeerConnectionFactory(openedDevice);
            AudioOptions options = new AudioOptions();
            options.echoCancellation = true;
            options.autoGainControl = true;
            options.noiseSuppression = true;
            openedSource = openedFactory.createAudioSource(options);
            openedTrack = openedFactory.createAudioTrack("eaglervoice", openedSource);
            openedTrack.setEnabled(false);
        } catch (RuntimeException | Error e) {
            if (openedTrack != null) {
                openedTrack.dispose();
            }
            if (openedSource != null) {
                openedSource.dispose();
            }
            if (openedFactory != null) {
                openedFactory.dispose();
            }
            if (openedDevice != null) {
                openedDevice.dispose();
            }
            if (e.getClass() == Error.class) {
                throw new IllegalStateException("Native WebRTC audio initialization failed", e);
            }
            throw e;
        }
        audioDevice = openedDevice;
        factory = openedFactory;
        source = openedSource;
        track = openedTrack;
    }

    boolean hasPeer(UUID id) {
        return peers.containsKey(id);
    }

    void microphone(boolean enabled) {
        track.setEnabled(enabled);
    }

    void connect(UUID id, boolean offer) {
        drop(id);
        Peer peer = new Peer(id);
        peers.put(id, peer);
        try {
            peer.connection = factory.createPeerConnection(config, peer);
            if (peer.connection != null) {
                peer.sender = peer.connection.addTrack(track, Collections.singletonList("voice"));
            }
            if (peer.sender == null) {
                peer.fail();
            } else if (offer) {
                peer.connection.createOffer(new RTCOfferOptions(), peer.descriptionObserver());
            }
        } catch (RuntimeException e) {
            peer.fail();
        }
    }

    void description(UUID id, String json) {
        Peer peer = peers.get(id);
        if (peer == null) {
            return;
        }
        try {
            JsonObject description = new JsonParser().parse(json).getAsJsonObject();
            String type = description.get("type").getAsString();
            if (!"offer".equals(type) && !"answer".equals(type)) {
                return;
            }
            boolean offer = "offer".equals(type);
            String sdp = description.get("sdp").getAsString();
            if (peer.remoteSdp != null || peer.settingRemote) {
                return;
            }
            peer.settingRemote = true;
            peer.connection.setRemoteDescription(new RTCSessionDescription(
                    offer ? RTCSdpType.OFFER : RTCSdpType.ANSWER, sdp), peer.setObserver(() -> {
                peer.remoteSdp = sdp;
                for (JsonObject candidate : peer.remoteCandidates) {
                    peer.addCandidate(candidate);
                }
                peer.remoteCandidates.clear();
                if (offer) {
                    peer.connection.createAnswer(new RTCAnswerOptions(), peer.descriptionObserver());
                }
            }));
        } catch (RuntimeException e) {
            peer.fail();
        }
    }

    void candidate(UUID id, String json) {
        Peer peer = peers.get(id);
        if (peer == null) {
            return;
        }
        try {
            JsonObject candidate = new JsonParser().parse(json).getAsJsonObject();
            if (peer.remoteSdp != null) {
                peer.addCandidate(candidate);
            } else if (peer.remoteCandidates.size() < CANDIDATE_LIMIT) {
                peer.remoteCandidates.add(candidate);
            }
        } catch (RuntimeException ignored) {
            // A malformed candidate can be skipped while other candidates are tried.
        }
    }

    void drop(UUID id) {
        Peer peer = peers.remove(id);
        if (peer != null && peer.connection != null) {
            try {
                if (peer.sender != null) {
                    peer.connection.removeTrack(peer.sender);
                }
            } finally {
                peer.connection.close();
                if (peer.sender != null) {
                    peer.sender.dispose();
                }
            }
        }
    }

    @Override
    public void close() {
        for (UUID id : new ArrayList<>(peers.keySet())) {
            drop(id);
        }
        track.dispose();
        source.dispose();
        factory.dispose();
        audioDevice.dispose();
    }

    static String midForLine(String sdp, int requestedLine) {
        int media = -1;
        for (String line : sdp.split("\\r?\\n")) {
            if (line.startsWith("m=")) {
                media++;
            } else if (media == requestedLine && line.startsWith("a=mid:")) {
                return line.substring(6).trim();
            }
        }
        return "";
    }

    private final class Peer implements PeerConnectionObserver {
        final UUID id;
        final ArrayList<JsonObject> remoteCandidates = new ArrayList<>();
        final ArrayList<JsonObject> localCandidates = new ArrayList<>();
        RTCPeerConnection connection;
        RTCRtpSender sender;
        String remoteSdp;
        boolean settingRemote;
        boolean localDescriptionSent;

        Peer(UUID id) {
            this.id = id;
        }

        void post(Runnable action) {
            worker.execute(() -> {
                if (peers.get(id) == this) {
                    try {
                        action.run();
                    } catch (RuntimeException e) {
                        fail();
                    }
                }
            });
        }

        @Override
        public void onIceCandidate(RTCIceCandidate candidate) {
            post(() -> {
                JsonObject json = new JsonObject();
                json.addProperty("candidate", candidate.sdp);
                json.addProperty("sdpMLineIndex", candidate.sdpMLineIndex);
                json.addProperty("sdpMid", candidate.sdpMid);
                if (localDescriptionSent) {
                    signal(Wire.ICE, json);
                } else if (localCandidates.size() < CANDIDATE_LIMIT) {
                    localCandidates.add(json);
                }
            });
        }

        @Override
        public void onConnectionChange(RTCPeerConnectionState state) {
            if (state == RTCPeerConnectionState.FAILED) {
                post(this::fail);
            }
        }

        void addCandidate(JsonObject candidate) {
            try {
                int index = candidate.get("sdpMLineIndex").getAsInt();
                if (index < 0 || index > 16) {
                    return;
                }
                String mid = candidate.has("sdpMid") && !candidate.get("sdpMid").isJsonNull()
                        ? candidate.get("sdpMid").getAsString() : midForLine(remoteSdp, index);
                connection.addIceCandidate(new RTCIceCandidate(mid, index, candidate.get("candidate").getAsString()));
            } catch (RuntimeException ignored) {
                // Older Eagler clients omit sdpMid, and some ICE records are browser-specific.
            }
        }

        void fail() {
            if (peers.get(id) == this) {
                drop(id);
                send.accept(Wire.peer(Wire.DROP, id));
            }
        }

        void signal(int type, JsonObject json) {
            byte[] data = json.toString().getBytes(StandardCharsets.UTF_8);
            if (data.length <= Wire.MAX_SIGNAL) {
                send.accept(Wire.signal(type, id, data));
            } else if (type == Wire.SDP) {
                fail();
            }
        }

        CreateSessionDescriptionObserver descriptionObserver() {
            return new CreateSessionDescriptionObserver() {
                @Override
                public void onSuccess(RTCSessionDescription description) {
                    post(() -> connection.setLocalDescription(description, setObserver(() -> {
                        JsonObject json = new JsonObject();
                        json.addProperty("type", description.sdpType == RTCSdpType.OFFER ? "offer" : "answer");
                        json.addProperty("sdp", description.sdp);
                        signal(Wire.SDP, json);
                        localDescriptionSent = true;
                        for (JsonObject candidate : localCandidates) {
                            signal(Wire.ICE, candidate);
                        }
                        localCandidates.clear();
                    })));
                }

                @Override
                public void onFailure(String error) {
                    post(Peer.this::fail);
                }
            };
        }

        SetSessionDescriptionObserver setObserver(Runnable success) {
            return new SetSessionDescriptionObserver() {
                @Override
                public void onSuccess() {
                    post(success);
                }

                @Override
                public void onFailure(String error) {
                    post(Peer.this::fail);
                }
            };
        }
    }
}
