package com.limelight.binding.input.virtual_controller.keyboard;

import android.view.KeyEvent;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ModifierStateTrackerTest {

    @Test
    public void singleTap_latchesOneShot_andReleasesAfterKey() {
        KeyBoardLayoutController.ModifierStateTracker tracker = new KeyBoardLayoutController.ModifierStateTracker();
        int shift = KeyEvent.KEYCODE_SHIFT_LEFT;

        tracker.onModifierDown(shift, 1000L);
        assertTrue(tracker.onModifierUp(shift, 1050L));
        assertEquals(KeyBoardLayoutController.ModifierMode.ONE_SHOT, tracker.getMode(shift));

        List<Integer> released = tracker.onNonModifierKeyPressed();
        assertEquals(1, released.size());
        assertEquals(Integer.valueOf(shift), released.get(0));
        assertEquals(KeyBoardLayoutController.ModifierMode.IDLE, tracker.getMode(shift));
    }

    @Test
    public void doubleTap_locksModifier_untilNextTap() {
        KeyBoardLayoutController.ModifierStateTracker tracker = new KeyBoardLayoutController.ModifierStateTracker();
        int ctrl = KeyEvent.KEYCODE_CTRL_LEFT;

        tracker.onModifierDown(ctrl, 1000L);
        assertTrue(tracker.onModifierUp(ctrl, 1050L));
        assertEquals(KeyBoardLayoutController.ModifierMode.ONE_SHOT, tracker.getMode(ctrl));

        tracker.onModifierDown(ctrl, 1200L);
        assertTrue(tracker.onModifierUp(ctrl, 1250L));
        assertEquals(KeyBoardLayoutController.ModifierMode.LOCKED, tracker.getMode(ctrl));

        List<Integer> released = tracker.onNonModifierKeyPressed();
        assertTrue(released.isEmpty());
        assertEquals(KeyBoardLayoutController.ModifierMode.LOCKED, tracker.getMode(ctrl));

        tracker.onModifierDown(ctrl, 2000L);
        assertFalse(tracker.onModifierUp(ctrl, 2050L));
        assertEquals(KeyBoardLayoutController.ModifierMode.IDLE, tracker.getMode(ctrl));
    }

    @Test
    public void longPress_locksModifier() {
        KeyBoardLayoutController.ModifierStateTracker tracker = new KeyBoardLayoutController.ModifierStateTracker();
        int alt = KeyEvent.KEYCODE_ALT_LEFT;

        tracker.onModifierDown(alt, 1000L);
        assertTrue(tracker.onModifierLongPress(alt));
        assertTrue(tracker.onModifierUp(alt, 1400L));
        assertEquals(KeyBoardLayoutController.ModifierMode.LOCKED, tracker.getMode(alt));
    }

    @Test
    public void chordHold_releasesOnUpWithoutLatching() {
        KeyBoardLayoutController.ModifierStateTracker tracker = new KeyBoardLayoutController.ModifierStateTracker();
        int shift = KeyEvent.KEYCODE_SHIFT_LEFT;

        tracker.onModifierDown(shift, 1000L);
        tracker.onNonModifierKeyPressed();
        assertFalse(tracker.onModifierUp(shift, 1200L));
        assertEquals(KeyBoardLayoutController.ModifierMode.IDLE, tracker.getMode(shift));
    }
}
