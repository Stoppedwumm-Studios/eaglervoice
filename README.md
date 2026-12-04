# EaglerVoice

EaglerVoice connects the built-in voice chat in [eaglercraft-fixed](https://github.com/StoppedwummPython/eaglercraft-fixed) with Minecraft Java Edition 1.8.8 clients running Forge or Legacy Fabric. Each Spigot backend has one shared voice room. WebRTC carries the audio directly between clients or through the configured TURN server.

## Server setup

1. Put `eaglervoice-spigot-1.8.8-0.1.0.jar` in the Spigot 1.8.8 backend's `plugins` directory. Behind a proxy, keep the backend private and use the proxy's usual UUID forwarding setup so both clients see the same player IDs.
2. Run [EaglerXServer](https://github.com/lax1dude/eaglerxserver) on BungeeCord or Velocity. In its `settings.cfg`, set `use_modernized_channel_names: false`. Inside `voice_service`, set `enable_voice_service: true` and `voice_backend_relayed_mode: true`.
3. Give this plugin ownership of the backend's `EAG|1.8-Voice-RPC` channel. If EaglerXBackendRPC is installed, set `backend_voice.enable_backend_voice_service: false` on this server or remove it if no other plugins need it. Start the proxy and backend.
4. Edit `plugins/EaglerVoice/config.yml` to configure the ICE servers advertised to both clients. The default uses STUN. Add your own TURN service for networks where peers cannot connect directly. Clients receive the TURN credentials in this configuration.

The backend accepts up to 16 simultaneous voice participants. The `eaglervoice.use` permission controls access and defaults to allowed.

## Client setup

| Client | Install | Use |
| --- | --- | --- |
| Eaglercraft | Use the linked fork through the configured WebSocket listener. | Open the existing voice menu, choose **Global** and grant microphone access. |
| Java Edition with Forge | Use Forge **11.15.0.1655** for 1.8.8. Place the Forge jar in `mods/`. | Open the pause menu and select **Global**, or press **F8** in-game. Use **V** to talk. |
| Java Edition with Legacy Fabric | Install the **1.8.8** profile from the [Legacy Fabric installer](https://legacyfabric.net/downloads.html). Place the Fabric jar in `mods/`. | Open the pause menu and select **Global**, or press **F8** in-game. Use **V** to talk. |

The Java pause menu shows the **Voice Channel** controls in the upper-right, like Eaglercraft. Select **Hold** to transmit while holding **V**, or **Toggle** to open and close the mic with separate presses. The choice is saved locally. A red microphone indicator appears while transmitting. Opening a menu, switching away from the game, or leaving voice mutes the mic and clears the toggle.

The Java mods use the system microphone and speakers without opening a browser. Use Java 8 with Forge. The mod jars include native WebRTC libraries for Windows x64, Linux x64 and ARM, and macOS x64 and ARM. The launcher and Minecraft runtime must also support the chosen architecture. Players using a completely stock Java client can still play on the server. Voice on Java Edition requires one of the client mods.

## Build

Run `python3 build.py` from the repository root with a JDK and Python 3 installed. The build downloads pinned dependencies, runs the signaling and microphone input tests and writes the three jars to `build/libs/`. The mod and plugin class files target Java 8.

The client packages [webrtc-java](https://github.com/devopvoid/webrtc-java) and its upstream license. The server implements the EaglerXServer Voice RPC v1 wire protocol and uses Minecraft plugin messages for Java client signaling.
