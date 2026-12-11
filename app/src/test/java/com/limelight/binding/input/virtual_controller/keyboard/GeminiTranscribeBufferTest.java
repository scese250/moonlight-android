package com.limelight.binding.input.virtual_controller.keyboard;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GeminiTranscribeBufferTest {

    @Test
    public void interimAndFinalSegments_joinWithCleanSpacing() {
        GeminiTranscribeBuffer buffer = new GeminiTranscribeBuffer();
        buffer.onInterim("Hola mun");
        assertEquals("Hola mun", buffer.getPreviewText());

        buffer.onFinal("Hola mundo");
        assertEquals("Hola mundo", buffer.getPreviewText());

        buffer.onInterim("de prueba");
        assertEquals("Hola mundo de prueba", buffer.getPreviewText());

        buffer.onFinal(".");
        assertEquals("Hola mundo.", buffer.getPreviewText());
    }

    @Test
    public void backspace_deletesPartialInterimWithoutReappearing() {
        GeminiTranscribeBuffer buffer = new GeminiTranscribeBuffer();
        buffer.onFinal("Hola");
        buffer.onInterim("mundo");
        assertEquals("Hola mundo", buffer.getPreviewText());

        assertTrue(buffer.backspace());
        assertEquals("Hola mund", buffer.getPreviewText());

        // Same interim segment growing must not re-inject deleted prefix
        buffer.onInterim("mundo nuevo");
        assertEquals("Hola mund nuevo", buffer.getPreviewText());

        buffer.onFinal("mundo nuevo");
        assertEquals("Hola mund nuevo", buffer.getPreviewText());
    }

    @Test
    public void backspace_returnsFalseWhenEmpty() {
        GeminiTranscribeBuffer buffer = new GeminiTranscribeBuffer();
        assertFalse(buffer.backspace());

        buffer.onFinal("a");
        assertTrue(buffer.backspace());
        assertEquals("", buffer.getPreviewText());
        assertFalse(buffer.backspace());
    }

    @Test
    public void consumeForInjection_clearsBufferAndSuppressesDuplicateMidTurnFinal() {
        GeminiTranscribeBuffer buffer = new GeminiTranscribeBuffer();
        buffer.onInterim("texto en vivo");

        String injected = buffer.consumeForInjection();
        assertEquals("texto en vivo", injected);
        assertEquals("", buffer.getPreviewText());
        assertFalse(buffer.hasText());

        buffer.onFinal("texto en vivo");
        assertEquals("", buffer.getPreviewText());
    }
}
