package com.limelight.binding.input.virtual_controller.keyboard;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.net.Uri;
import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.limelight.LimeLog;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

/**
 * Streams 16 kHz mono PCM microphone audio to Gemini Live API using gemini-transcribe-live-1
 * and emits interim and finalized transcription segments.
 */
public class GeminiTranscribeLiveClient {
    public static final String MODEL_NAME = "gemini-transcribe-live-1";
    public static final String MODEL_RESOURCE = "models/" + MODEL_NAME;
    public static final int SAMPLE_RATE_HZ = 16000;
    private static final int PCM_CHUNK_BYTES = 3200; // ~100ms at 16 kHz, 16-bit mono
    private static final String LIVE_WS_ENDPOINT =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent";

    public interface Callback {
        void onConnected();
        void onInterimTranscription(@NonNull String text);
        void onFinalTranscription(@NonNull String text);
        void onError(@NonNull String message);
        void onClosed();
    }

    static final class ServerEvent {
        final boolean setupComplete;
        final String interimText;
        final String finalText;
        final String errorMessage;

        ServerEvent(boolean setupComplete, String interimText, String finalText, String errorMessage) {
            this.setupComplete = setupComplete;
            this.interimText = interimText;
            this.finalText = finalText;
            this.errorMessage = errorMessage;
        }
    }

    private final OkHttpClient httpClient;
    private final AtomicBoolean active = new AtomicBoolean(false);
    private final AtomicBoolean setupDone = new AtomicBoolean(false);

    private WebSocket webSocket;
    private AudioRecord audioRecord;
    private ExecutorService audioExecutor;

    public GeminiTranscribeLiveClient() {
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .pingInterval(20, TimeUnit.SECONDS)
                .build();
    }

    public boolean isActive() {
        return active.get();
    }

    public synchronized void start(@NonNull String apiKey, @NonNull Callback callback) {
        stop();
        String trimmedKey = apiKey.trim();
        if (trimmedKey.isEmpty()) {
            callback.onError("Missing Google API Key");
            return;
        }

        active.set(true);
        setupDone.set(false);

        String url = Uri.parse(LIVE_WS_ENDPOINT)
                .buildUpon()
                .appendQueryParameter("key", trimmedKey)
                .build()
                .toString();

        Request request = new Request.Builder().url(url).build();
        webSocket = httpClient.newWebSocket(request, new WebSocketListener() {
            @Override
            public void onOpen(@NonNull WebSocket ws, @NonNull Response response) {
                if (!active.get()) {
                    ws.close(1000, "cancelled");
                    return;
                }
                ws.send(buildSetupMessageJson());
            }

            @Override
            public void onMessage(@NonNull WebSocket ws, @NonNull String text) {
                handleServerPayload(text, callback);
            }

            @Override
            public void onMessage(@NonNull WebSocket ws, @NonNull ByteString bytes) {
                handleServerPayload(bytes.utf8(), callback);
            }

            @Override
            public void onClosing(@NonNull WebSocket ws, int code, @NonNull String reason) {
                ws.close(code, reason);
            }

            @Override
            public void onClosed(@NonNull WebSocket ws, int code, @NonNull String reason) {
                boolean wasActive = active.getAndSet(false);
                stopAudioCapture();
                if (wasActive) {
                    callback.onClosed();
                }
            }

            @Override
            public void onFailure(@NonNull WebSocket ws, @NonNull Throwable t, @Nullable Response response) {
                boolean wasActive = active.getAndSet(false);
                stopAudioCapture();
                if (wasActive) {
                    String detail = t.getMessage();
                    if (response != null) {
                        detail = "HTTP " + response.code() + (detail != null ? ": " + detail : "");
                    }
                    callback.onError(detail != null ? detail : "WebSocket failure");
                }
            }
        });
    }

    public synchronized void stop() {
        active.set(false);
        setupDone.set(false);
        stopAudioCapture();
        if (webSocket != null) {
            try {
                webSocket.send(buildAudioStreamEndJson());
                webSocket.close(1000, "stopped");
            } catch (Exception ignored) {
            }
            webSocket = null;
        }
    }

    private void handleServerPayload(String payload, Callback callback) {
        if (!active.get() || payload == null || payload.isEmpty()) {
            return;
        }
        ServerEvent event = parseServerMessage(payload);
        if (event.errorMessage != null && !event.errorMessage.isEmpty()) {
            LimeLog.warning("Gemini Transcribe error: " + event.errorMessage);
            stop();
            callback.onError(event.errorMessage);
            return;
        }
        if (event.setupComplete && setupDone.compareAndSet(false, true)) {
            callback.onConnected();
            startAudioCapture(callback);
        }
        if (event.interimText != null && !event.interimText.isEmpty()) {
            callback.onInterimTranscription(event.interimText);
        }
        if (event.finalText != null && !event.finalText.isEmpty()) {
            callback.onFinalTranscription(event.finalText);
        }
    }

    @SuppressLint("MissingPermission")
    private synchronized void startAudioCapture(Callback callback) {
        if (!active.get()) {
            return;
        }
        int minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
        );
        int bufferSize = Math.max(minBuf, PCM_CHUNK_BYTES * 4);

        AudioRecord record = createAudioRecord(bufferSize);
        if (record == null || record.getState() != AudioRecord.STATE_INITIALIZED) {
            if (record != null) {
                record.release();
            }
            stop();
            callback.onError("AudioRecord initialization failed");
            return;
        }

        audioRecord = record;
        audioExecutor = Executors.newSingleThreadExecutor();
        final AudioRecord activeRecord = record;
        audioExecutor.execute(() -> {
            byte[] pcmBuffer = new byte[PCM_CHUNK_BYTES];
            try {
                activeRecord.startRecording();
                while (active.get() && activeRecord.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                    int read = activeRecord.read(pcmBuffer, 0, pcmBuffer.length);
                    if (read > 0 && active.get() && webSocket != null) {
                        webSocket.send(buildAudioChunkJson(pcmBuffer, read));
                    } else if (read < 0) {
                        break;
                    }
                }
            } catch (Exception e) {
                if (active.get()) {
                    callback.onError(e.getMessage() != null ? e.getMessage() : "Microphone capture error");
                }
            }
        });
    }

    @SuppressLint("MissingPermission")
    private AudioRecord createAudioRecord(int bufferSize) {
        AudioRecord record = new AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
        );
        if (record.getState() == AudioRecord.STATE_INITIALIZED) {
            return record;
        }
        record.release();
        return new AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
        );
    }

    private synchronized void stopAudioCapture() {
        if (audioRecord != null) {
            try {
                if (audioRecord.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                    audioRecord.stop();
                }
            } catch (IllegalStateException ignored) {
            }
            try {
                audioRecord.release();
            } catch (Exception ignored) {
            }
            audioRecord = null;
        }
        if (audioExecutor != null) {
            audioExecutor.shutdownNow();
            audioExecutor = null;
        }
    }

    @NonNull
    static String buildSetupMessageJson() {
        JsonObject generationConfig = new JsonObject();
        JsonArray modalities = new JsonArray();
        modalities.add("TEXT");
        generationConfig.add("responseModalities", modalities);

        JsonObject setup = new JsonObject();
        setup.addProperty("model", MODEL_RESOURCE);
        setup.add("generationConfig", generationConfig);
        setup.add("inputAudioTranscription", new JsonObject());

        JsonObject root = new JsonObject();
        root.add("setup", setup);
        return root.toString();
    }

    @NonNull
    static String buildAudioChunkJson(@NonNull byte[] pcmBytes, int length) {
        String base64 = Base64.encodeToString(pcmBytes, 0, length, Base64.NO_WRAP);
        JsonObject audio = new JsonObject();
        audio.addProperty("mimeType", "audio/pcm;rate=" + SAMPLE_RATE_HZ);
        audio.addProperty("data", base64);

        JsonObject realtimeInput = new JsonObject();
        realtimeInput.add("audio", audio);

        JsonObject root = new JsonObject();
        root.add("realtimeInput", realtimeInput);
        return root.toString();
    }

    @NonNull
    static String buildAudioStreamEndJson() {
        JsonObject realtimeInput = new JsonObject();
        realtimeInput.addProperty("audioStreamEnd", true);

        JsonObject root = new JsonObject();
        root.add("realtimeInput", realtimeInput);
        return root.toString();
    }

    @NonNull
    static ServerEvent parseServerMessage(@NonNull String json) {
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (!parsed.isJsonObject()) {
                return new ServerEvent(false, null, null, null);
            }
            JsonObject root = parsed.getAsJsonObject();

            if (root.has("error") && root.get("error").isJsonObject()) {
                JsonObject err = root.getAsJsonObject("error");
                String msg = err.has("message") ? err.get("message").getAsString() : err.toString();
                return new ServerEvent(false, null, null, msg);
            }

            boolean setupComplete = root.has("setupComplete") || root.has("setup_complete");
            JsonObject serverContent = getObjectField(root, "serverContent", "server_content");
            if (serverContent == null) {
                return new ServerEvent(setupComplete, null, null, null);
            }

            String interim = extractTextField(serverContent, "interimInputTranscription", "interim_input_transcription");
            String finalized = extractTextField(serverContent, "inputTranscription", "input_transcription");

            if (finalized == null || finalized.isEmpty()) {
                finalized = extractModelTurnText(serverContent);
            }

            return new ServerEvent(setupComplete, interim, finalized, null);
        } catch (Exception e) {
            return new ServerEvent(false, null, null, null);
        }
    }

    @Nullable
    private static JsonObject getObjectField(JsonObject obj, String camelKey, String snakeKey) {
        if (obj.has(camelKey) && obj.get(camelKey).isJsonObject()) {
            return obj.getAsJsonObject(camelKey);
        }
        if (obj.has(snakeKey) && obj.get(snakeKey).isJsonObject()) {
            return obj.getAsJsonObject(snakeKey);
        }
        return null;
    }

    @Nullable
    private static String extractTextField(JsonObject obj, String camelKey, String snakeKey) {
        JsonObject child = getObjectField(obj, camelKey, snakeKey);
        if (child != null && child.has("text") && !child.get("text").isJsonNull()) {
            return child.get("text").getAsString();
        }
        return null;
    }

    @Nullable
    private static String extractModelTurnText(JsonObject serverContent) {
        JsonObject modelTurn = getObjectField(serverContent, "modelTurn", "model_turn");
        if (modelTurn == null || !modelTurn.has("parts") || !modelTurn.get("parts").isJsonArray()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (JsonElement el : modelTurn.getAsJsonArray("parts")) {
            if (el.isJsonObject()) {
                JsonObject part = el.getAsJsonObject();
                if (part.has("text") && !part.get("text").isJsonNull()) {
                    sb.append(part.get("text").getAsString());
                }
            }
        }
        return sb.length() > 0 ? sb.toString() : null;
    }
}
