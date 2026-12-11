package com.limelight.binding.input.virtual_controller.keyboard;

import android.util.Base64;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33})
public class GeminiTranscribeLiveClientTest {

    @Test
    public void buildSetupMessageJson_configuresGeminiTranscribeLive1() {
        JsonObject root = JsonParser.parseString(GeminiTranscribeLiveClient.buildSetupMessageJson()).getAsJsonObject();
        JsonObject setup = root.getAsJsonObject("setup");

        assertEquals("models/gemini-transcribe-live-1", setup.get("model").getAsString());
        assertEquals(
                "TEXT",
                setup.getAsJsonObject("generationConfig").getAsJsonArray("responseModalities").get(0).getAsString()
        );
        assertTrue(setup.has("inputAudioTranscription"));
    }

    @Test
    public void buildAudioChunkJson_encodesPcm16kMonoPayload() {
        byte[] sample = new byte[]{1, 2, 3, 4};
        JsonObject root = JsonParser.parseString(GeminiTranscribeLiveClient.buildAudioChunkJson(sample, sample.length))
                .getAsJsonObject();
        JsonObject audio = root.getAsJsonObject("realtimeInput").getAsJsonObject("audio");

        assertEquals("audio/pcm;rate=16000", audio.get("mimeType").getAsString());
        byte[] decoded = Base64.decode(audio.get("data").getAsString(), Base64.DEFAULT);
        assertArrayEquals(sample, decoded);
    }

    @Test
    public void parseServerMessage_handlesSetupInterimFinalAndErrors() {
        GeminiTranscribeLiveClient.ServerEvent setupEvent =
                GeminiTranscribeLiveClient.parseServerMessage("{\"setupComplete\":{}}");
        assertTrue(setupEvent.setupComplete);
        assertNull(setupEvent.errorMessage);

        GeminiTranscribeLiveClient.ServerEvent interimEvent =
                GeminiTranscribeLiveClient.parseServerMessage(
                        "{\"serverContent\":{\"interimInputTranscription\":{\"text\":\"Hola\"}}}"
                );
        assertFalse(interimEvent.setupComplete);
        assertEquals("Hola", interimEvent.interimText);
        assertNull(interimEvent.finalText);

        GeminiTranscribeLiveClient.ServerEvent finalEvent =
                GeminiTranscribeLiveClient.parseServerMessage(
                        "{\"server_content\":{\"input_transcription\":{\"text\":\"Hola mundo\"}}}"
                );
        assertEquals("Hola mundo", finalEvent.finalText);

        GeminiTranscribeLiveClient.ServerEvent errorEvent =
                GeminiTranscribeLiveClient.parseServerMessage(
                        "{\"error\":{\"code\":401,\"message\":\"API key not valid\"}}"
                );
        assertEquals("API key not valid", errorEvent.errorMessage);
    }
}
