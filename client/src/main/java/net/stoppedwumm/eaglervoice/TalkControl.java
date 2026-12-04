package net.stoppedwumm.eaglervoice;

final class TalkControl {
    enum Mode {
        HOLD,
        TOGGLE
    }

    private Mode mode;
    private boolean keyWasDown;
    private boolean transmitting;

    boolean update(Mode nextMode, boolean keyDown, boolean ready) {
        boolean pressed = keyDown && !keyWasDown;
        keyWasDown = keyDown;
        if (mode != nextMode || !ready) {
            mode = nextMode;
            transmitting = false;
        } else if (mode == Mode.HOLD) {
            transmitting = keyDown && (pressed || transmitting);
        } else if (pressed) {
            transmitting = !transmitting;
        }
        return transmitting;
    }
}
