package net.stoppedwumm.eaglervoice;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static net.stoppedwumm.eaglervoice.TalkControl.Mode.HOLD;
import static net.stoppedwumm.eaglervoice.TalkControl.Mode.TOGGLE;

public final class TalkControlTest {
    public static void main(String[] args) throws IOException {
        TalkControl input = new TalkControl();
        check(!input.update(HOLD, false, true), "starts muted");
        check(input.update(HOLD, true, true), "hold starts on press");
        check(input.update(HOLD, true, true), "hold stays live while pressed");
        check(!input.update(HOLD, false, true), "hold stops on release");

        check(!input.update(TOGGLE, false, true), "changing mode mutes");
        check(input.update(TOGGLE, true, true), "toggle opens on press");
        check(input.update(TOGGLE, true, true), "holding the key does not toggle again");
        check(input.update(TOGGLE, false, true), "toggle survives key release");
        check(!input.update(TOGGLE, true, true), "second press closes mic");
        check(!input.update(TOGGLE, false, true), "second release leaves mic muted");
        check(input.update(TOGGLE, true, true), "third press opens mic again");
        check(!input.update(TOGGLE, true, false), "losing focus or leaving voice mutes");
        check(!input.update(TOGGLE, true, true), "held key does not reopen mic on return");
        check(!input.update(TOGGLE, false, true), "release re-arms mic");
        check(input.update(TOGGLE, true, true), "fresh press after return opens mic");
        check(!input.update(HOLD, true, true), "changing mode while holding V mutes");

        Path directory = Files.createTempDirectory("eaglervoice-test");
        Path file = directory.resolve("voice.properties");
        try {
            VoiceSettings settings = new VoiceSettings(file);
            check(settings.mode() == HOLD, "hold is the default");
            settings.setMode(TOGGLE);
            check(new VoiceSettings(file).mode() == TOGGLE, "toggle survives restart");
        } finally {
            Files.deleteIfExists(file);
            Files.delete(directory);
        }
        System.out.println("Microphone input tests passed");
    }

    private static void check(boolean passed, String label) {
        if (!passed) {
            throw new AssertionError(label);
        }
    }
}
