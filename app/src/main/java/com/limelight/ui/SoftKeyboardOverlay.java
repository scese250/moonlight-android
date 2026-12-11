package com.limelight.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.TextView;

import com.limelight.R;
import com.limelight.binding.input.KeyboardTranslator;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.input.KeyboardPacket;

import java.nio.charset.StandardCharsets;

/**
 * Floating text input bar and accessory key strip anchored above the Android soft keyboard.
 */
public class SoftKeyboardOverlay {

    private static final int UTF8_CHUNK_SIZE = 512;

    public interface Callbacks {
        void onSwitchToNativeKeyboard();
        void onRequestCloseIme();
        void onSendKey(short vkCode, byte modifiers);
        void onSendUtf8Text(String text);
        void onPasteRequested();
        void onTogglePan(boolean enabled);
    }

    public static final class TextDelta {
        public final int backspaces;
        public final String insertedText;

        public TextDelta(int backspaces, String insertedText) {
            this.backspaces = backspaces;
            this.insertedText = insertedText;
        }
    }

    private final View rootOverlay;
    private final StreamInputEditText editText;
    private final TextView sendButton;
    private final TextView modeToggleButton;
    private final TextView panToggleButton;
    private final TextView ctrlButton;
    private final TextView altButton;
    private final TextView winButton;
    private final TextView shiftButton;
    private final Callbacks callbacks;
    private final KeyCharacterMap keyCharacterMap = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD);

    private boolean liveMode;
    private boolean panEnabled;
    private boolean ctrlLatched = false;
    private boolean altLatched = false;
    private boolean winLatched = false;
    private boolean shiftLatched = false;
    private boolean programmaticEdit = false;
    private String lastSyncedText = "";

    public SoftKeyboardOverlay(View rootOverlay, Callbacks callbacks, boolean initialLiveMode, boolean initialPanEnabled) {
        this.rootOverlay = rootOverlay;
        this.callbacks = callbacks;
        this.liveMode = initialLiveMode;
        this.panEnabled = initialPanEnabled;

        this.editText = rootOverlay.findViewById(R.id.softKeyboardEditText);
        this.sendButton = rootOverlay.findViewById(R.id.softKeyboardSendBtn);
        this.modeToggleButton = rootOverlay.findViewById(R.id.softKeyModeToggle);
        this.panToggleButton = rootOverlay.findViewById(R.id.softKeyPanToggle);
        this.ctrlButton = rootOverlay.findViewById(R.id.softKeyCtrl);
        this.altButton = rootOverlay.findViewById(R.id.softKeyAlt);
        this.winButton = rootOverlay.findViewById(R.id.softKeyWin);
        this.shiftButton = rootOverlay.findViewById(R.id.softKeyShift);

        bindAccessoryKeys();
        bindEditor();
        updateModeUi();
        updateModifierPills();
    }

    /**
     * Computes minimal backspace count and inserted suffix between two strings.
     */
    public static TextDelta computeTextDelta(String previous, String current) {
        String prev = previous == null ? "" : previous;
        String curr = current == null ? "" : current;

        int minLen = Math.min(prev.length(), curr.length());
        int commonPrefix = 0;
        while (commonPrefix < minLen && prev.charAt(commonPrefix) == curr.charAt(commonPrefix)) {
            commonPrefix++;
        }

        // Avoid splitting inside a UTF-16 surrogate pair.
        if (commonPrefix > 0 && Character.isHighSurrogate(prev.charAt(commonPrefix - 1))) {
            commonPrefix--;
        }

        int backspaces = Character.codePointCount(prev, commonPrefix, prev.length());
        String inserted = curr.substring(commonPrefix);
        return new TextDelta(backspaces, inserted);
    }

    private void bindAccessoryKeys() {
        rootOverlay.findViewById(R.id.softKeyEsc).setOnClickListener(v -> sendKeyWithLatchedModifiers((short) KeyboardTranslator.VK_ESCAPE));
        rootOverlay.findViewById(R.id.softKeyTab).setOnClickListener(v -> sendKeyWithLatchedModifiers((short) KeyboardTranslator.VK_TAB));
        rootOverlay.findViewById(R.id.softKeyLeft).setOnClickListener(v -> sendKeyWithLatchedModifiers((short) KeyboardTranslator.VK_LEFT));
        rootOverlay.findViewById(R.id.softKeyDown).setOnClickListener(v -> sendKeyWithLatchedModifiers((short) KeyboardTranslator.VK_DOWN));
        rootOverlay.findViewById(R.id.softKeyUp).setOnClickListener(v -> sendKeyWithLatchedModifiers((short) KeyboardTranslator.VK_UP));
        rootOverlay.findViewById(R.id.softKeyRight).setOnClickListener(v -> sendKeyWithLatchedModifiers((short) KeyboardTranslator.VK_RIGHT));
        rootOverlay.findViewById(R.id.softKeyDel).setOnClickListener(v -> sendKeyWithLatchedModifiers((short) 46)); // VK_DELETE

        ctrlButton.setOnClickListener(v -> {
            ctrlLatched = !ctrlLatched;
            updateModifierPills();
        });
        altButton.setOnClickListener(v -> {
            altLatched = !altLatched;
            updateModifierPills();
        });
        winButton.setOnClickListener(v -> {
            winLatched = !winLatched;
            updateModifierPills();
        });
        shiftButton.setOnClickListener(v -> {
            shiftLatched = !shiftLatched;
            updateModifierPills();
        });

        rootOverlay.findViewById(R.id.softKeyPaste).setOnClickListener(v -> {
            if (callbacks != null) {
                callbacks.onPasteRequested();
            }
        });

        modeToggleButton.setOnClickListener(v -> {
            liveMode = !liveMode;
            clearInputBuffer();
            updateModeUi();
        });

        if (panToggleButton != null) {
            panToggleButton.setOnClickListener(v -> {
                panEnabled = !panEnabled;
                updatePanUi();
                if (callbacks != null) {
                    callbacks.onTogglePan(panEnabled);
                }
            });
            updatePanUi();
        }

        rootOverlay.findViewById(R.id.softKeySwitchNative).setOnClickListener(v -> {
            if (callbacks != null) {
                callbacks.onSwitchToNativeKeyboard();
            }
        });

        rootOverlay.findViewById(R.id.softKeyClose).setOnClickListener(v -> {
            if (callbacks != null) {
                callbacks.onRequestCloseIme();
            }
        });
    }

    private void bindEditor() {
        editText.setOnEmptyBackspaceListener(count -> {
            if (liveMode && callbacks != null) {
                byte mods = consumeLatchedModifiers();
                for (int i = 0; i < count; i++) {
                    callbacks.onSendKey((short) KeyboardTranslator.VK_BACK_SPACE, mods);
                }
            }
        });

        editText.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                submitOrEnter();
                return true;
            }
            return false;
        });

        editText.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN) {
                submitOrEnter();
                return true;
            }
            return false;
        });

        editText.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (programmaticEdit || !liveMode || callbacks == null) {
                    return;
                }
                String current = s.toString();
                if (current.equals(lastSyncedText)) {
                    return;
                }

                // If a non-shift modifier (Ctrl/Alt/Win) is latched and user typed 1 character,
                // send it as a key combo rather than UTF-8 text so shortcuts like Ctrl+C work.
                if (hasShortcutModifierLatched() && current.length() == lastSyncedText.length() + 1) {
                    TextDelta delta = computeTextDelta(lastSyncedText, current);
                    if (delta.backspaces == 0 && delta.insertedText.length() == 1) {
                        if (trySendCharAsModifiedKey(delta.insertedText.charAt(0))) {
                            programmaticEdit = true;
                            s.replace(0, s.length(), lastSyncedText);
                            programmaticEdit = false;
                            return;
                        }
                    }
                }

                TextDelta delta = computeTextDelta(lastSyncedText, current);
                lastSyncedText = current;

                if (delta.backspaces > 0) {
                    for (int i = 0; i < delta.backspaces; i++) {
                        callbacks.onSendKey((short) KeyboardTranslator.VK_BACK_SPACE, (byte) 0);
                    }
                }
                if (!delta.insertedText.isEmpty()) {
                    sendUtf8Chunked(delta.insertedText);
                    if (shiftLatched) {
                        shiftLatched = false;
                        updateModifierPills();
                    }
                }
            }
        });

        sendButton.setOnClickListener(v -> submitOrEnter());
    }

    private void submitOrEnter() {
        if (callbacks == null) {
            return;
        }
        if (liveMode) {
            byte mods = consumeLatchedModifiers();
            callbacks.onSendKey((short) KeyboardTranslator.VK_RETURN, mods);
            clearInputBuffer();
        } else {
            Editable text = editText.getText();
            String payload = text != null ? text.toString() : "";
            if (!payload.isEmpty()) {
                sendUtf8Chunked(payload);
            }
            byte mods = consumeLatchedModifiers();
            callbacks.onSendKey((short) KeyboardTranslator.VK_RETURN, mods);
            clearInputBuffer();
        }
    }

    private boolean hasShortcutModifierLatched() {
        return ctrlLatched || altLatched || winLatched;
    }

    private boolean trySendCharAsModifiedKey(char ch) {
        KeyEvent[] events = keyCharacterMap.getEvents(new char[]{ch});
        if (events == null || events.length == 0) {
            return false;
        }
        for (KeyEvent ev : events) {
            if (ev.getAction() == KeyEvent.ACTION_DOWN) {
                int vk = mapKeyCodeToVk(ev.getKeyCode());
                if (vk != 0) {
                    byte mods = consumeLatchedModifiers();
                    if (ev.isShiftPressed()) {
                        mods |= KeyboardPacket.MODIFIER_SHIFT;
                    }
                    callbacks.onSendKey((short) vk, mods);
                    return true;
                }
            }
        }
        return false;
    }

    private int mapKeyCodeToVk(int keyCode) {
        if (keyCode >= KeyEvent.KEYCODE_A && keyCode <= KeyEvent.KEYCODE_Z) {
            return KeyboardTranslator.VK_A + (keyCode - KeyEvent.KEYCODE_A);
        }
        if (keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9) {
            return KeyboardTranslator.VK_0 + (keyCode - KeyEvent.KEYCODE_0);
        }
        if (keyCode == KeyEvent.KEYCODE_SPACE) {
            return KeyboardTranslator.VK_SPACE;
        }
        return 0;
    }

    private void sendUtf8Chunked(String text) {
        if (callbacks == null || text == null || text.isEmpty()) {
            return;
        }
        byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);
        int offset = 0;
        while (offset < utf8.length) {
            int end = Math.min(offset + UTF8_CHUNK_SIZE, utf8.length);
            while (end < utf8.length && (utf8[end] & 0xC0) == 0x80) {
                end--;
            }
            if (end <= offset) {
                end = Math.min(offset + UTF8_CHUNK_SIZE, utf8.length);
            }
            callbacks.onSendUtf8Text(new String(utf8, offset, end - offset, StandardCharsets.UTF_8));
            offset = end;
        }
    }

    private void sendKeyWithLatchedModifiers(short vkCode) {
        if (callbacks == null) {
            return;
        }
        byte mods = consumeLatchedModifiers();
        callbacks.onSendKey(vkCode, mods);
    }

    private byte consumeLatchedModifiers() {
        byte mods = 0;
        if (ctrlLatched) mods |= KeyboardPacket.MODIFIER_CTRL;
        if (altLatched) mods |= KeyboardPacket.MODIFIER_ALT;
        if (winLatched) mods |= KeyboardPacket.MODIFIER_META;
        if (shiftLatched) mods |= KeyboardPacket.MODIFIER_SHIFT;

        if (mods != 0) {
            ctrlLatched = false;
            altLatched = false;
            winLatched = false;
            shiftLatched = false;
            updateModifierPills();
        }
        return mods;
    }

    private void updateModifierPills() {
        ctrlButton.setBackgroundResource(ctrlLatched ? R.drawable.bg_soft_kb_pill_active : R.drawable.bg_soft_kb_pill);
        altButton.setBackgroundResource(altLatched ? R.drawable.bg_soft_kb_pill_active : R.drawable.bg_soft_kb_pill);
        winButton.setBackgroundResource(winLatched ? R.drawable.bg_soft_kb_pill_active : R.drawable.bg_soft_kb_pill);
        shiftButton.setBackgroundResource(shiftLatched ? R.drawable.bg_soft_kb_pill_active : R.drawable.bg_soft_kb_pill);
    }

    private void updateModeUi() {
        Context ctx = rootOverlay.getContext();
        if (liveMode) {
            modeToggleButton.setText(R.string.soft_kb_mode_live);
            modeToggleButton.setBackgroundResource(R.drawable.bg_soft_kb_pill_active);
            editText.setHint(R.string.soft_kb_hint_live);
            editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
            sendButton.setText(R.string.soft_kb_enter);
        } else {
            modeToggleButton.setText(R.string.soft_kb_mode_draft);
            modeToggleButton.setBackgroundResource(R.drawable.bg_soft_kb_pill);
            editText.setHint(R.string.soft_kb_hint_draft);
            editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            editText.setMaxLines(3);
            sendButton.setText(R.string.soft_kb_send);
        }
        editText.setImeOptions(EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        if (editText.getText() != null) {
            editText.setSelection(editText.getText().length());
        }
    }

    private void updatePanUi() {
        if (panToggleButton == null) {
            return;
        }
        panToggleButton.setBackgroundResource(panEnabled ? R.drawable.bg_soft_kb_pill_active : R.drawable.bg_soft_kb_pill);
        panToggleButton.setTextColor(panEnabled ? 0xFFFFFFFF : 0xFFE2E8F0);
    }

    public void clearInputBuffer() {
        programmaticEdit = true;
        editText.setText("");
        lastSyncedText = "";
        programmaticEdit = false;
    }

    public void show() {
        rootOverlay.setVisibility(View.VISIBLE);
        editText.setCursorVisible(true);
        editText.requestFocus();
    }

    public void hide() {
        clearInputBuffer();
        consumeLatchedModifiers();
        rootOverlay.setVisibility(View.GONE);
    }

    public boolean isVisible() {
        return rootOverlay.getVisibility() == View.VISIBLE;
    }

    public View getInputView() {
        return editText;
    }

    public void setBottomOffsetPx(int bottomPx) {
        rootOverlay.setTranslationY(-Math.max(0, bottomPx));
    }

    public int getBarHeight() {
        return rootOverlay.getHeight();
    }

    public void setLiveMode(boolean liveMode) {
        if (this.liveMode != liveMode) {
            this.liveMode = liveMode;
            clearInputBuffer();
            updateModeUi();
        }
    }

    public static void pasteClipboardText(Context context, NvConnection conn) {
        if (context == null || conn == null) {
            return;
        }
        ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null || !clipboard.hasPrimaryClip()) {
            return;
        }
        ClipData clip = clipboard.getPrimaryClip();
        if (clip != null && clip.getItemCount() > 0) {
            CharSequence text = clip.getItemAt(0).getText();
            if (text != null && text.length() > 0) {
                conn.sendUtf8Text(text.toString());
            }
        }
    }
}
