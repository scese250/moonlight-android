package com.limelight.binding.input.virtual_controller.keyboard;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class KeyBoardMouseStickButtonTest {

    @Test
    public void computeDelta_suppressesWithinDeadzone() {
        int[] zero = KeyBoardMouseStickButton.computeDelta(0.05f, 0.05f, 0.12f, 20f, false);
        assertEquals(0, zero[0]);
        assertEquals(0, zero[1]);
    }

    @Test
    public void computeDelta_scalesWithSensitivityAndRespectsInvertY() {
        int[] normal = KeyBoardMouseStickButton.computeDelta(1f, 0.5f, 0.12f, 20f, false);
        int[] higher = KeyBoardMouseStickButton.computeDelta(1f, 0.5f, 0.12f, 40f, false);
        int[] inverted = KeyBoardMouseStickButton.computeDelta(1f, 0.5f, 0.12f, 20f, true);

        assertTrue(normal[0] > 0);
        assertTrue(normal[1] < 0); // +Y stick up -> -Y mouse move up
        assertTrue(higher[0] > normal[0]);
        assertEquals(normal[0], inverted[0]);
        assertEquals(-normal[1], inverted[1]);
    }
}
