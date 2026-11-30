package com.sanasoftware.zamangames;

import android.view.KeyEvent;
import java.util.HashMap;
import java.util.Map;

/** Physical gamepad bindings: which game button a physical button presses. Saved per system as "phys=logical,phys=logical". */
public final class PadBindings {
    private PadBindings() { }

    /** Game buttons the user can rebind, with Arabic names. */
    public static final int[] LOGICAL = {
        KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y,
        KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
        KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_SELECT,
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT
    };

    public static boolean isLogical(int code) {
        for (int c : LOGICAL) if (c == code) return true;
        return false;
    }

    /** A physical key the pad can send (buttons and d-pad keys). Menu/Back/volume keys are not game keys. */
    public static boolean isPadKey(int code) {
        return isLogical(code) || code == KeyEvent.KEYCODE_BUTTON_THUMBL || code == KeyEvent.KEYCODE_BUTTON_THUMBR || code == KeyEvent.KEYCODE_DPAD_CENTER;
    }

    public static Map<Integer, Integer> parse(String s) {
        Map<Integer, Integer> m = new HashMap<>();
        if (s == null || s.isEmpty()) return m;
        for (String part : s.split(",")) {
            String[] kv = part.split("=");
            if (kv.length != 2) continue;
            try {
                int p = Integer.parseInt(kv[0].trim()), l = Integer.parseInt(kv[1].trim());
                if (isPadKey(p) && (l == -1 || isLogical(l))) m.put(p, l);
            } catch (NumberFormatException ignored) { }
        }
        return m;
    }

    public static String format(Map<Integer, Integer> m) {
        StringBuilder sb = new StringBuilder();
        for (int c : new java.util.TreeSet<>(m.keySet())) {
            if (sb.length() > 0) sb.append(',');
            sb.append(c).append('=').append(m.get(c));
        }
        return sb.toString();
    }

    /** The game button for a physical key. Unmapped keys press their own game button; thumb clicks press nothing (-1). */
    public static int translate(Map<Integer, Integer> m, int physical) {
        Integer l = m.get(physical);
        if (l != null) return l;
        return isLogical(physical) ? physical : -1;
    }

    /** Binds physical -> logical. One physical key presses one game button. A bound game button stops answering to its own default key. */
    public static void bind(Map<Integer, Integer> m, int physical, int logical) {
        if (!isPadKey(physical) || !isLogical(logical)) return;
        m.put(physical, logical);
        // Stop the default key of this game button from also pressing it, unless that key was itself rebound.
        if (physical != logical && !m.containsKey(logical)) m.put(logical, -1);
    }
}
