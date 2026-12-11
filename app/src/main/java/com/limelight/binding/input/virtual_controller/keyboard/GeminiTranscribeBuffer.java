package com.limelight.binding.input.virtual_controller.keyboard;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Maintains editable preview state for Transcribe Live, reconciling interim/finalized segments
 * with local backspace deletions and explicit user injection.
 */
public class GeminiTranscribeBuffer {
    private final StringBuilder confirmed = new StringBuilder();
    private String currentInterim = "";
    private String rawInterim = "";
    private String suppressedPrefix = "";

    public synchronized void onInterim(@Nullable String interimText) {
        String safe = interimText != null ? interimText : "";
        rawInterim = safe;
        if (safe.isEmpty()) {
            currentInterim = "";
            return;
        }
        currentInterim = stripSuppressedPrefix(safe);
    }

    public synchronized void onFinal(@Nullable String finalizedSegment) {
        String safe = finalizedSegment != null ? finalizedSegment : "";
        String clean = stripSuppressedPrefix(safe);
        suppressedPrefix = "";
        rawInterim = "";
        currentInterim = "";
        if (!clean.isEmpty()) {
            appendWithSpacing(confirmed, clean);
        }
    }

    public synchronized boolean backspace() {
        String preview = getPreviewText();
        if (preview.isEmpty()) {
            return false;
        }
        int cutIndex = preview.offsetByCodePoints(preview.length(), -1);
        String truncated = preview.substring(0, cutIndex);
        confirmed.setLength(0);
        confirmed.append(truncated);
        if (!rawInterim.isEmpty()) {
            suppressedPrefix = rawInterim;
        }
        currentInterim = "";
        return true;
    }

    @NonNull
    public synchronized String consumeForInjection() {
        String text = getPreviewText().trim();
        if (text.isEmpty()) {
            return "";
        }
        confirmed.setLength(0);
        currentInterim = "";
        if (!rawInterim.isEmpty()) {
            suppressedPrefix = rawInterim;
        }
        return text;
    }

    @NonNull
    public synchronized String getPreviewText() {
        return joinWithSpacing(confirmed.toString(), currentInterim);
    }

    public synchronized boolean hasText() {
        return !getPreviewText().trim().isEmpty() || confirmed.length() > 0;
    }

    public synchronized void clear() {
        confirmed.setLength(0);
        currentInterim = "";
        rawInterim = "";
        suppressedPrefix = "";
    }

    private String stripSuppressedPrefix(String incoming) {
        if (suppressedPrefix.isEmpty()) {
            return incoming;
        }
        if (incoming.startsWith(suppressedPrefix)) {
            return incoming.substring(suppressedPrefix.length());
        }
        String trimmedSuppressed = suppressedPrefix.trim();
        String trimmedIncoming = incoming.trim();
        if (!trimmedSuppressed.isEmpty() && trimmedIncoming.startsWith(trimmedSuppressed)) {
            return trimmedIncoming.substring(trimmedSuppressed.length());
        }
        return incoming;
    }

    private static void appendWithSpacing(StringBuilder target, String addition) {
        String joined = joinWithSpacing(target.toString(), addition);
        target.setLength(0);
        target.append(joined);
    }

    @NonNull
    static String joinWithSpacing(@NonNull String base, @NonNull String addition) {
        if (addition.isEmpty()) {
            return base;
        }
        if (base.isEmpty()) {
            return trimLeadingSpaces(addition);
        }
        char lastBase = base.charAt(base.length() - 1);
        char firstAddition = addition.charAt(0);
        boolean baseEndsWithSpace = Character.isWhitespace(lastBase);
        boolean additionStartsWithSpace = Character.isWhitespace(firstAddition);
        boolean additionStartsWithPunct = isAttachedPunctuation(firstAddition);

        if (baseEndsWithSpace && additionStartsWithSpace) {
            return base + trimLeadingSpaces(addition);
        }
        if (baseEndsWithSpace && additionStartsWithPunct) {
            return base.substring(0, base.length() - 1) + addition;
        }
        if (!baseEndsWithSpace && !additionStartsWithSpace && !additionStartsWithPunct) {
            return base + " " + addition;
        }
        return base + addition;
    }

    private static String trimLeadingSpaces(String value) {
        int idx = 0;
        while (idx < value.length() && Character.isWhitespace(value.charAt(idx))) {
            idx++;
        }
        return idx == 0 ? value : value.substring(idx);
    }

    private static boolean isAttachedPunctuation(char c) {
        return c == '.' || c == ',' || c == '!' || c == '?' || c == ';' || c == ':'
                || c == ')' || c == ']' || c == '"';
    }
}
