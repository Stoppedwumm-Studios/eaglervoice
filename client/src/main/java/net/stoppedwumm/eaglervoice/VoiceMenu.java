package net.stoppedwumm.eaglervoice;

import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

import static net.stoppedwumm.eaglervoice.MinecraftAccess.field;
import static net.stoppedwumm.eaglervoice.MinecraftAccess.gameClass;
import static net.stoppedwumm.eaglervoice.MinecraftAccess.method;

/** Voice controls in the upper-right of Minecraft's pause screen. */
final class VoiceMenu {
    private static final float SCALE = 0.75f;
    private static final int GREEN = 0x66DD66;
    private static final int RED = 0xFF7777;
    private static final int GRAY = 0xAAAAAA;
    private static final int CHANNEL_ROW = 20;
    private static final int MODE_ROW = 41;
    private static final int ROW_HEIGHT = 15;

    enum Action {
        OFF("OFF", CHANNEL_ROW),
        GLOBAL("GLOBAL", CHANNEL_ROW),
        HOLD("HOLD", MODE_ROW),
        TOGGLE("TOGGLE", MODE_ROW);

        final String label;
        final int y;

        Action(String label, int y) {
            this.label = label;
            this.y = y;
        }
    }

    private final MinecraftAccess game;
    private final Class<?> pauseScreen;
    private final Field width;
    private final Field height;
    private final Field displayWidth;
    private final Field displayHeight;
    private final Field font;
    private final Method stringWidth;
    private final Method drawText;
    private final Method drawRect;
    private final Constructor<?> scaledResolution;
    private final Method scaledWidth;
    private final Method scaledHeight;

    VoiceMenu(MinecraftAccess game, boolean fabric) throws ReflectiveOperationException {
        this.game = game;
        Class<?> mc = game.minecraft().getClass();
        Class<?> screen = gameClass(fabric, "class_388", "net.minecraft.client.gui.GuiScreen", "axu");
        Class<?> gui = gameClass(fabric, "class_372", "net.minecraft.client.gui.Gui", "avp");
        Class<?> renderer = gameClass(fabric, "class_370", "net.minecraft.client.gui.FontRenderer", "avn");
        Class<?> resolution = gameClass(fabric, "class_389", "net.minecraft.client.gui.ScaledResolution", "avr");
        pauseScreen = gameClass(fabric, "class_385", "net.minecraft.client.gui.GuiIngameMenu", "axp");
        width = field(screen, fabric, "field_1230", "width", "field_146294_l", "l");
        height = field(screen, fabric, "field_1231", "height", "field_146295_m", "m");
        displayWidth = field(mc, fabric, "field_3801", "displayWidth", "field_71443_c", "d");
        displayHeight = field(mc, fabric, "field_3802", "displayHeight", "field_71440_d", "e");
        font = field(mc, fabric, "field_3814", "fontRendererObj", "field_71466_p", "k");
        stringWidth = method(renderer, fabric, "method_954", "getStringWidth", "func_78256_a", "a", String.class);
        drawText = method(renderer, fabric, "method_956", "drawStringWithShadow", "func_175063_a", "a",
                String.class, float.class, float.class, int.class);
        scaledResolution = resolution.getConstructor(mc);
        scaledWidth = method(resolution, fabric, "method_1045", "getScaledWidth", "func_78326_a", "a");
        scaledHeight = method(resolution, fabric, "method_1046", "getScaledHeight", "func_78328_b", "b");
        drawRect = method(gui, fabric, "method_988", "drawRect", "func_73734_a", "a",
                int.class, int.class, int.class, int.class, int.class);
    }

    void draw(int mouseX, int mouseY, VoiceSession.View voice, TalkControl.Mode mode)
            throws ReflectiveOperationException {
        Object screen = game.screen();
        if (!pauseScreen.isInstance(screen)) {
            return;
        }
        Object renderer = font.get(game.minecraft());
        int right = width.getInt(screen) - 5;
        text(renderer, "Voice Channel", right - textWidth(renderer, "Voice Channel"), 5, 0xFFCC22);
        float x = (mouseX - right) / SCALE;
        float y = (mouseY - 15) / SCALE;
        GL11.glPushMatrix();
        try {
            GL11.glTranslatef(right, 15, 0);
            GL11.glScalef(SCALE, SCALE, 1);
            rightText(renderer, voice.state.label, 5, voice.state.color);
            button(renderer, Action.OFF, !voice.state.enabled, x, y);
            button(renderer, Action.GLOBAL, voice.state.enabled, x, y);
            button(renderer, Action.HOLD, mode == TalkControl.Mode.HOLD, x, y);
            button(renderer, Action.TOGGLE, mode == TalkControl.Mode.TOGGLE, x, y);
            rightText(renderer, mode == TalkControl.Mode.HOLD ? "Hold 'V' to speak" : "Press 'V' to toggle mic",
                    63, GREEN);
            if (voice.state == VoiceSession.State.CONNECTED) {
                drawListeners(renderer, voice.listeners, height.getInt(screen));
            }
        } finally {
            GL11.glPopMatrix();
        }
    }

    void drawLiveMic() throws ReflectiveOperationException {
        if (game.screen() != null) {
            return;
        }
        Object mc = game.minecraft();
        Object resolution = scaledResolution.newInstance(mc);
        int x = (int) scaledWidth.invoke(resolution) / 2 + 77;
        int y = (int) scaledHeight.invoke(resolution) - 57;
        Object renderer = font.get(mc);
        String label = "Mic on";
        text(renderer, label, x - 4 - textWidth(renderer, label), y + 2, RED);
        int color = 0xFFE65050;
        drawRect.invoke(null, x + 3, y, x + 7, y + 6, color);
        drawRect.invoke(null, x + 1, y + 4, x + 2, y + 8, color);
        drawRect.invoke(null, x + 8, y + 4, x + 9, y + 8, color);
        drawRect.invoke(null, x + 2, y + 8, x + 8, y + 9, color);
        drawRect.invoke(null, x + 4, y + 9, x + 6, y + 11, color);
    }

    Action click() throws ReflectiveOperationException {
        Object screen = game.screen();
        if (!pauseScreen.isInstance(screen) || Mouse.getEventButton() != 0 || !Mouse.getEventButtonState()) {
            return null;
        }
        int w = width.getInt(screen);
        int h = height.getInt(screen);
        Object mc = game.minecraft();
        int mouseX = Mouse.getEventX() * w / displayWidth.getInt(mc);
        int mouseY = h - Mouse.getEventY() * h / displayHeight.getInt(mc) - 1;
        float x = (mouseX - (w - 5)) / SCALE;
        float y = (mouseY - 15) / SCALE;
        Object renderer = font.get(mc);
        for (Action action : Action.values()) {
            if (contains(renderer, action, x, y)) {
                return action;
            }
        }
        return null;
    }

    private int buttonWidth(Object renderer, Action action) throws ReflectiveOperationException {
        return textWidth(renderer, action.label) + 6;
    }

    private int buttonLeft(Object renderer, Action action) throws ReflectiveOperationException {
        int left = -buttonWidth(renderer, action);
        if (action == Action.OFF) {
            left -= buttonWidth(renderer, Action.GLOBAL) + 3;
        } else if (action == Action.HOLD) {
            left -= buttonWidth(renderer, Action.TOGGLE) + 3;
        }
        return left;
    }

    private boolean contains(Object renderer, Action action, float x, float y) throws ReflectiveOperationException {
        int left = buttonLeft(renderer, action);
        return x >= left && x < left + buttonWidth(renderer, action)
                && y >= action.y && y < action.y + ROW_HEIGHT;
    }

    private void button(Object renderer, Action action, boolean selected, float x, float y)
            throws ReflectiveOperationException {
        int left = buttonLeft(renderer, action);
        int right = left + buttonWidth(renderer, action);
        int bottom = action.y + ROW_HEIGHT;
        if (selected || contains(renderer, action, x, y)) {
            drawRect.invoke(null, left, action.y, right, bottom, selected ? 0xFFCCCCCC : 0xFF777777);
            drawRect.invoke(null, left + 1, action.y + 1, right - 1, bottom - 1, 0xFF222222);
        }
        int color = selected ? GREEN : action.y == CHANNEL_ROW ? RED : GRAY;
        text(renderer, action.label, left + 3, action.y + 4, color);
    }

    private void drawListeners(Object renderer, List<String> listeners, int screenHeight)
            throws ReflectiveOperationException {
        rightText(renderer, "Players Listening:", 84, RED);
        int y = 98;
        for (String player : listeners) {
            if (15 + (y + 10) * SCALE > screenHeight) {
                break;
            }
            rightText(renderer, player, y, GRAY);
            y += 12;
        }
    }

    private int textWidth(Object renderer, String text) throws ReflectiveOperationException {
        return (int) stringWidth.invoke(renderer, text);
    }

    private void rightText(Object renderer, String text, int y, int color) throws ReflectiveOperationException {
        text(renderer, text, -textWidth(renderer, text), y, color);
    }

    private void text(Object renderer, String text, int x, int y, int color) throws ReflectiveOperationException {
        drawText.invoke(renderer, text, (float) x, (float) y, color);
    }
}
