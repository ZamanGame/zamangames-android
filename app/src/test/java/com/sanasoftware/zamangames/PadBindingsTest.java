package com.sanasoftware.zamangames;

import static org.junit.Assert.assertEquals;
import android.view.KeyEvent;
import java.util.Map;
import org.junit.Test;

public class PadBindingsTest {
    @Test public void defaultsPassThrough() {
        Map<Integer, Integer> m = PadBindings.parse("");
        assertEquals(KeyEvent.KEYCODE_BUTTON_A, PadBindings.translate(m, KeyEvent.KEYCODE_BUTTON_A));
        assertEquals(-1, PadBindings.translate(m, KeyEvent.KEYCODE_BUTTON_THUMBL));
    }
    @Test public void bindMovesTheButton() {
        Map<Integer, Integer> m = PadBindings.parse("");
        PadBindings.bind(m, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_A);
        assertEquals(KeyEvent.KEYCODE_BUTTON_A, PadBindings.translate(m, KeyEvent.KEYCODE_BUTTON_X));
        assertEquals(-1, PadBindings.translate(m, KeyEvent.KEYCODE_BUTTON_A));   // A no longer presses A
    }
    @Test public void swapWorks() {
        Map<Integer, Integer> m = PadBindings.parse("");
        PadBindings.bind(m, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B);
        PadBindings.bind(m, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_A);
        assertEquals(KeyEvent.KEYCODE_BUTTON_B, PadBindings.translate(m, KeyEvent.KEYCODE_BUTTON_A));
        assertEquals(KeyEvent.KEYCODE_BUTTON_A, PadBindings.translate(m, KeyEvent.KEYCODE_BUTTON_B));
    }
    @Test public void roundTripAndGarbage() {
        Map<Integer, Integer> m = PadBindings.parse("96=97,97=96");
        assertEquals(PadBindings.format(m), PadBindings.format(PadBindings.parse(PadBindings.format(m))));
        assertEquals(0, PadBindings.parse("x=1,5=5,,=").size());
    }
}
