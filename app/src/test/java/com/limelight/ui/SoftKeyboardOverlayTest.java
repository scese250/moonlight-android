package com.limelight.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class SoftKeyboardOverlayTest {

    @Test
    public void computeTextDelta_appendsNewCharacters() {
        SoftKeyboardOverlay.TextDelta delta = SoftKeyboardOverlay.computeTextDelta("Hola", "Hola mundo");
        assertEquals(0, delta.backspaces);
        assertEquals(" mundo", delta.insertedText);
    }

    @Test
    public void computeTextDelta_autocorrectReplacement() {
        SoftKeyboardOverlay.TextDelta delta = SoftKeyboardOverlay.computeTextDelta("hla", "hola");
        assertEquals(2, delta.backspaces);
        assertEquals("ola", delta.insertedText);
    }

    @Test
    public void computeTextDelta_deletesSuffix() {
        SoftKeyboardOverlay.TextDelta delta = SoftKeyboardOverlay.computeTextDelta("camión", "cam");
        assertEquals(3, delta.backspaces);
        assertEquals("", delta.insertedText);
    }

    @Test
    public void computeTextDelta_handlesSpanishAccentsAndPunctuation() {
        SoftKeyboardOverlay.TextDelta delta = SoftKeyboardOverlay.computeTextDelta("", "¿Cómo estás, ñandú?");
        assertEquals(0, delta.backspaces);
        assertEquals("¿Cómo estás, ñandú?", delta.insertedText);
    }

    @Test
    public void computeTextDelta_doesNotSplitSurrogatePairs() {
        String prev = "\uD83D\uDE00";
        String curr = "\uD83D\uDE01";
        SoftKeyboardOverlay.TextDelta delta = SoftKeyboardOverlay.computeTextDelta(prev, curr);
        assertEquals(1, delta.backspaces);
        assertEquals(curr, delta.insertedText);
    }
}
