package net.stoppedwumm.eaglervoice;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;

final class VoiceSettings {
    private static final Logger LOG = Logger.getLogger("EaglerVoice");
    private static final String MODE_KEY = "talkMode";

    private final Path file;
    private TalkControl.Mode mode = TalkControl.Mode.HOLD;

    VoiceSettings(Path file) {
        this.file = file;
        if (Files.isRegularFile(file)) {
            try (InputStream input = Files.newInputStream(file)) {
                Properties properties = new Properties();
                properties.load(input);
                mode = TalkControl.Mode.valueOf(properties.getProperty(MODE_KEY, mode.name()));
            } catch (IOException | IllegalArgumentException e) {
                LOG.log(Level.WARNING, "Could not read the microphone mode. Using Hold.", e);
            }
        }
    }

    TalkControl.Mode mode() {
        return mode;
    }

    void setMode(TalkControl.Mode next) {
        if (mode == next) {
            return;
        }
        mode = next;
        try {
            Files.createDirectories(file.getParent());
            try (OutputStream output = Files.newOutputStream(file)) {
                Properties properties = new Properties();
                properties.setProperty(MODE_KEY, mode.name());
                properties.store(output, "EaglerVoice microphone settings");
            }
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Could not save the microphone mode", e);
        }
    }
}
