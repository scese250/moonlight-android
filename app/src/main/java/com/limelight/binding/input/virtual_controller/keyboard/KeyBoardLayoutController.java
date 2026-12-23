/**
 * Created by Karim Mreisi.
 */

package com.limelight.binding.input.virtual_controller.keyboard;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.nio.charset.StandardCharsets;

import com.limelight.Game;
import com.limelight.R;
import com.limelight.preferences.PreferenceConfiguration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class KeyBoardLayoutController {
    private static final Set<Integer> MODIFIER_KEY_CODES = new HashSet<>();
    private static final Set<Integer> SPECIAL_KEY_CODES = new HashSet<>();
    private static final Set<Integer> REPEATABLE_KEY_CODES = new HashSet<>();
    private static final long POPUP_DURATION_MS = 75;
    private static final long LONG_CLICK_LOCK_MS = 300;
    private static final long DOUBLE_TAP_LOCK_MS = 350;
    private static final long REPEAT_INITIAL_DELAY_MS = 350;
    private static final long REPEAT_INTERVAL_MS = 55;

    public enum ModifierMode {
        IDLE,
        ONE_SHOT,
        LOCKED
    }

    /**
     * Tracks modifier state transitions (IDLE -> ONE_SHOT -> LOCKED -> IDLE).
     */
    public static class ModifierStateTracker {
        private final Map<Integer, ModifierMode> states = new HashMap<>();
        private final Map<Integer, Long> downTimestamps = new HashMap<>();
        private final Map<Integer, Long> lastTapTimestamps = new HashMap<>();
        private final Map<Integer, Boolean> activeHold = new HashMap<>();
        private final Set<Integer> consumedWhileHeld = new HashSet<>();
        private final Set<Integer> clearOnUp = new HashSet<>();

        public void onModifierDown(int keyCode, long nowMs) {
            ModifierMode current = getMode(keyCode);
            downTimestamps.put(keyCode, nowMs);
            activeHold.put(keyCode, true);
            consumedWhileHeld.remove(keyCode);

            if (current == ModifierMode.LOCKED) {
                clearOnUp.add(keyCode);
            } else if (current == ModifierMode.ONE_SHOT) {
                Long lastTap = lastTapTimestamps.get(keyCode);
                if (lastTap != null && (nowMs - lastTap) <= DOUBLE_TAP_LOCK_MS) {
                    states.put(keyCode, ModifierMode.LOCKED);
                    clearOnUp.remove(keyCode);
                } else {
                    clearOnUp.add(keyCode);
                }
            } else {
                clearOnUp.remove(keyCode);
            }
        }

        public boolean onModifierLongPress(int keyCode) {
            if (!Boolean.TRUE.equals(activeHold.get(keyCode))) {
                return false;
            }
            states.put(keyCode, ModifierMode.LOCKED);
            clearOnUp.remove(keyCode);
            return true;
        }

        /**
         * @return true if the modifier key should remain held (ONE_SHOT or LOCKED) after release.
         */
        public boolean onModifierUp(int keyCode, long nowMs) {
            activeHold.put(keyCode, false);
            if (consumedWhileHeld.remove(keyCode)) {
                states.put(keyCode, ModifierMode.IDLE);
                clearOnUp.remove(keyCode);
                return false;
            }
            if (clearOnUp.remove(keyCode)) {
                states.put(keyCode, ModifierMode.IDLE);
                return false;
            }
            if (getMode(keyCode) == ModifierMode.LOCKED) {
                return true;
            }
            states.put(keyCode, ModifierMode.ONE_SHOT);
            lastTapTimestamps.put(keyCode, nowMs);
            return true;
        }

        public List<Integer> onNonModifierKeyPressed() {
            List<Integer> toRelease = new ArrayList<>();
            for (Map.Entry<Integer, Boolean> entry : activeHold.entrySet()) {
                if (Boolean.TRUE.equals(entry.getValue())) {
                    consumedWhileHeld.add(entry.getKey());
                }
            }
            for (Map.Entry<Integer, ModifierMode> entry : states.entrySet()) {
                if (entry.getValue() == ModifierMode.ONE_SHOT) {
                    entry.setValue(ModifierMode.IDLE);
                    toRelease.add(entry.getKey());
                }
            }
            return toRelease;
        }

        public ModifierMode getMode(int keyCode) {
            ModifierMode mode = states.get(keyCode);
            return mode == null ? ModifierMode.IDLE : mode;
        }

        public boolean isActive(int keyCode) {
            return getMode(keyCode) != ModifierMode.IDLE;
        }

        public void resetAll() {
            states.clear();
            downTimestamps.clear();
            lastTapTimestamps.clear();
            activeHold.clear();
            consumedWhileHeld.clear();
            clearOnUp.clear();
        }
    }

    private final Context context;
    private final PreferenceConfiguration prefConfig;
    private ViewCallbacks viewCallbacks;
    private FrameLayout frame_layout = null;
    private final Handler handler;
    public boolean shown = false;
    private final LinearLayout keyboardView;
    private PopupWindow keyPopup;
    private TextView keyPopupText;
    private Runnable hidePopupRunnable;

    public static final int REQUEST_RECORD_AUDIO_PERMISSION = 4102;
    private static final int UTF8_CHUNK_SIZE = 512;

    interface TextSender {
        void sendUtf8(String chunk);
    }

    private View fnRowView;
    private View esRowView;
    private View keysContainerView;
    private View transcribeBarView;
    private TextView transcribePreviewText;
    private ImageView transcribeBtn;
    private TextView collapseBtn;
    private TextView fnToggleBtn;
    private TextView esToggleBtn;
    private boolean showFnRow;
    private boolean showEsRow = false;
    private boolean keysCollapsed = false;
    private int normalKeyboardHeight = 0;

    private final GeminiTranscribeBuffer transcribeBuffer = new GeminiTranscribeBuffer();
    private final GeminiTranscribeLiveClient transcribeClient = new GeminiTranscribeLiveClient();
    private boolean transcribeActive = false;
    private boolean transcribeConnecting = false;
    private boolean swallowedTranscribeBackDown = false;
    private boolean pendingInjectOnEnterUp = false;
    private boolean lastInjectWasText = false;
    private TextSender textSenderOverride;

    private final ModifierStateTracker modifierTracker = new ModifierStateTracker();
    private final Map<Integer, View> modifierViews = new HashMap<>();
    private final Map<Integer, TextView> digitKeyViews = new HashMap<>();
    private final Map<Integer, Runnable> longClickRunnables = new HashMap<>();

    private static final int[] DIGIT_KEYCODES = {
            KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_5,
            KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_0
    };
    private static final String[] DIGIT_LABELS_NORMAL = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"};
    private static final String[] DIGIT_LABELS_SHIFT = {"!", "\"", "·", "$", "%", "&", "/", "(", ")", "="};
    private static final String[] DIGIT_LABELS_ALTGR = {"|", "@", "#", "~", "€", "¬", "7", "8", "9", "0"};
    private Runnable activeRepeatRunnable;
    private float dragStartRawX;
    private float dragStartRawY;
    private int dragStartMarginLeft;
    private int dragStartMarginTop;
    private long lastDragTapTime = 0;
    private boolean userDraggedPosition = false;
    private View.OnLayoutChangeListener initialPositionListener;

    static {
        MODIFIER_KEY_CODES.add(KeyEvent.KEYCODE_ALT_LEFT);
        MODIFIER_KEY_CODES.add(KeyEvent.KEYCODE_ALT_RIGHT);
        MODIFIER_KEY_CODES.add(KeyEvent.KEYCODE_CTRL_LEFT);
        MODIFIER_KEY_CODES.add(KeyEvent.KEYCODE_CTRL_RIGHT);
        MODIFIER_KEY_CODES.add(KeyEvent.KEYCODE_SHIFT_LEFT);
        MODIFIER_KEY_CODES.add(KeyEvent.KEYCODE_SHIFT_RIGHT);
        MODIFIER_KEY_CODES.add(KeyEvent.KEYCODE_META_LEFT);
        MODIFIER_KEY_CODES.add(KeyEvent.KEYCODE_META_RIGHT);

        SPECIAL_KEY_CODES.add(KeyEvent.KEYCODE_TAB);
        SPECIAL_KEY_CODES.add(KeyEvent.KEYCODE_ENTER);
        SPECIAL_KEY_CODES.add(KeyEvent.KEYCODE_SPACE);
        SPECIAL_KEY_CODES.add(KeyEvent.KEYCODE_DEL);
        SPECIAL_KEY_CODES.add(KeyEvent.KEYCODE_FORWARD_DEL);
        SPECIAL_KEY_CODES.add(KeyEvent.KEYCODE_ESCAPE);
        SPECIAL_KEY_CODES.add(KeyEvent.KEYCODE_CAPS_LOCK);
        SPECIAL_KEY_CODES.add(KeyEvent.KEYCODE_INSERT);
        SPECIAL_KEY_CODES.add(KeyEvent.KEYCODE_DPAD_UP);
        SPECIAL_KEY_CODES.add(KeyEvent.KEYCODE_DPAD_DOWN);
        SPECIAL_KEY_CODES.add(KeyEvent.KEYCODE_DPAD_LEFT);
        SPECIAL_KEY_CODES.add(KeyEvent.KEYCODE_DPAD_RIGHT);
        SPECIAL_KEY_CODES.add(KeyEvent.KEYCODE_PAGE_UP);
        SPECIAL_KEY_CODES.add(KeyEvent.KEYCODE_PAGE_DOWN);
        SPECIAL_KEY_CODES.add(KeyEvent.KEYCODE_MOVE_HOME);
        SPECIAL_KEY_CODES.add(KeyEvent.KEYCODE_MOVE_END);

        REPEATABLE_KEY_CODES.add(KeyEvent.KEYCODE_DEL);
        REPEATABLE_KEY_CODES.add(KeyEvent.KEYCODE_FORWARD_DEL);
        REPEATABLE_KEY_CODES.add(KeyEvent.KEYCODE_SPACE);
        REPEATABLE_KEY_CODES.add(KeyEvent.KEYCODE_DPAD_UP);
        REPEATABLE_KEY_CODES.add(KeyEvent.KEYCODE_DPAD_DOWN);
        REPEATABLE_KEY_CODES.add(KeyEvent.KEYCODE_DPAD_LEFT);
        REPEATABLE_KEY_CODES.add(KeyEvent.KEYCODE_DPAD_RIGHT);
    }

    public boolean isModifierKeyPressed(int keyCode) {
        return modifierTracker.isActive(keyCode);
    }

    private boolean isModifierKey(int keyCode) {
        return prefConfig.stickyModifierKey && MODIFIER_KEY_CODES.contains(keyCode);
    }

    private boolean isSpecialKey(int keyCode) {
        return SPECIAL_KEY_CODES.contains(keyCode) || MODIFIER_KEY_CODES.contains(keyCode);
    }

    private boolean isShiftActive() {
        return modifierTracker.isActive(KeyEvent.KEYCODE_SHIFT_LEFT)
                || modifierTracker.isActive(KeyEvent.KEYCODE_SHIFT_RIGHT);
    }

    private boolean isCtrlActive() {
        return modifierTracker.isActive(KeyEvent.KEYCODE_CTRL_LEFT)
                || modifierTracker.isActive(KeyEvent.KEYCODE_CTRL_RIGHT);
    }

    private boolean isAltActive() {
        return modifierTracker.isActive(KeyEvent.KEYCODE_ALT_LEFT)
                || modifierTracker.isActive(KeyEvent.KEYCODE_ALT_RIGHT);
    }

    private boolean isAltGrActive() {
        return isCtrlActive() && isAltActive();
    }

    public KeyBoardLayoutController(FrameLayout layout, final Context context, PreferenceConfiguration prefConfig) {
        this.frame_layout = layout;
        this.context = context;
        this.prefConfig = prefConfig;
        this.showFnRow = !prefConfig.compactNativeKeyboard;
        this.keyboardView = (LinearLayout) LayoutInflater.from(context).inflate(R.layout.layout_axixi_keyboard, null);
        this.handler = new Handler(Looper.getMainLooper());
        initKeyPopup();
        initHeaderControls();
        initKeyboard();
        applyRowVisibility();
    }

    public void setViewCallbacks(ViewCallbacks viewCallbacks) {
        this.viewCallbacks = viewCallbacks;
    }

    public Handler getHandler() {
        return handler;
    }

    private void initHeaderControls() {
        keysContainerView = keyboardView.findViewById(R.id.axKeyboardKeysContainer);
        fnRowView = keyboardView.findViewById(R.id.axKeyboardFnRow);
        esRowView = keyboardView.findViewById(R.id.axKeyboardEsRow);
        fnToggleBtn = keyboardView.findViewById(R.id.axKeyboardBtnFn);
        esToggleBtn = keyboardView.findViewById(R.id.axKeyboardBtnEs);
        transcribeBtn = keyboardView.findViewById(R.id.axKeyboardBtnTranscribe);
        collapseBtn = keyboardView.findViewById(R.id.axKeyboardBtnCollapse);
        transcribeBarView = keyboardView.findViewById(R.id.axKeyboardTranscribeBar);
        transcribePreviewText = keyboardView.findViewById(R.id.axKeyboardTranscribePreview);
        updateTranscribeControlsVisibility();
        updateCollapseUi();
        updateTranscribeBarUi();
    }

    void setTextSenderForTest(TextSender sender) {
        this.textSenderOverride = sender;
    }

    GeminiTranscribeBuffer getTranscribeBufferForTest() {
        return transcribeBuffer;
    }

    void updateTranscribeControlsVisibility() {
        if (transcribeBtn != null) {
            boolean hasKey = prefConfig != null && prefConfig.hasGeminiApiKey();
            transcribeBtn.setVisibility(hasKey ? View.VISIBLE : View.GONE);
            if (!hasKey && (transcribeActive || transcribeConnecting)) {
                stopTranscribeLive();
            }
        }
    }

    private void updateCollapseUi() {
        if (keysContainerView != null) {
            keysContainerView.setVisibility(keysCollapsed ? View.GONE : View.VISIBLE);
        }
        if (collapseBtn != null) {
            collapseBtn.setText(keysCollapsed ? R.string.transcribe_live_show_kb : R.string.transcribe_live_hide_kb);
            collapseBtn.setBackgroundResource(keysCollapsed
                    ? R.drawable.bg_ax_keyboard_button_oneshot
                    : R.drawable.bg_ax_keyboard_button);
        }
    }

    private void updateTranscribeBarUi() {
        boolean showBar = transcribeActive || transcribeConnecting || transcribeBuffer.hasText();
        int desiredVisibility = showBar ? View.VISIBLE : View.GONE;
        boolean visibilityChanged = transcribeBarView != null && transcribeBarView.getVisibility() != desiredVisibility;
        if (transcribeBarView != null) {
            transcribeBarView.setVisibility(desiredVisibility);
        }
        if (transcribeBtn != null) {
            boolean recordingVisual = transcribeActive || transcribeConnecting;
            transcribeBtn.setBackgroundResource(recordingVisual
                    ? R.drawable.bg_ax_keyboard_button_recording
                    : R.drawable.bg_ax_keyboard_button);
        }
        if (transcribePreviewText != null) {
            String preview = transcribeBuffer.getPreviewText();
            if (!preview.isEmpty()) {
                transcribePreviewText.setText(preview);
            } else if (transcribeConnecting) {
                transcribePreviewText.setText(R.string.transcribe_live_connecting);
            } else if (transcribeActive) {
                transcribePreviewText.setText(R.string.transcribe_live_listening);
            } else {
                transcribePreviewText.setText("");
            }
        }
        if (visibilityChanged && keysCollapsed) {
            adjustKeyboardHeightForCollapsedState(false);
        }
    }

    private void applyRowVisibility() {
        if (fnRowView != null) {
            fnRowView.setVisibility(showFnRow ? View.VISIBLE : View.GONE);
        }
        if (esRowView != null) {
            esRowView.setVisibility(showEsRow ? View.VISIBLE : View.GONE);
        }
        if (fnToggleBtn != null) {
            fnToggleBtn.setBackgroundResource(showFnRow ? R.drawable.bg_ax_keyboard_button_oneshot : R.drawable.bg_ax_keyboard_button);
        }
        if (esToggleBtn != null) {
            esToggleBtn.setBackgroundResource(showEsRow ? R.drawable.bg_ax_keyboard_button_oneshot : R.drawable.bg_ax_keyboard_button);
        }
    }

    private void initKeyboard() {
        @SuppressLint("ClickableViewAccessibility")
        View.OnTouchListener touchListener = (View v, MotionEvent event) -> {
            int eventAction = event.getActionMasked();
            String tag = (String) v.getTag();
            if (tag == null) {
                return false;
            }
            if (TextUtils.equals("hide", tag)) {
                if (eventAction == MotionEvent.ACTION_UP || eventAction == MotionEvent.ACTION_CANCEL) {
                    hide();
                }
                return true;
            }
            if (TextUtils.equals("ctrl_fn", tag)) {
                if (eventAction == MotionEvent.ACTION_UP) {
                    showFnRow = !showFnRow;
                    applyRowVisibility();
                }
                return true;
            }
            if (TextUtils.equals("ctrl_es", tag)) {
                if (eventAction == MotionEvent.ACTION_UP) {
                    showEsRow = !showEsRow;
                    applyRowVisibility();
                }
                return true;
            }
            if (TextUtils.equals("ctrl_collapse", tag)) {
                if (eventAction == MotionEvent.ACTION_UP) {
                    toggleKeysCollapsed();
                }
                return true;
            }
            if (TextUtils.equals("ctrl_transcribe", tag)) {
                if (eventAction == MotionEvent.ACTION_UP) {
                    toggleTranscribeLive();
                }
                return true;
            }
            if (TextUtils.equals("ctrl_transcribe_back", tag)) {
                if (eventAction == MotionEvent.ACTION_DOWN || eventAction == MotionEvent.ACTION_POINTER_DOWN) {
                    triggerKeyDownHaptic();
                    v.setBackgroundResource(R.drawable.bg_ax_keyboard_button_confirm);
                    handleTranscribeBackspace();
                    startTranscribeBackspaceRepeat();
                } else if (eventAction == MotionEvent.ACTION_UP
                        || eventAction == MotionEvent.ACTION_POINTER_UP
                        || eventAction == MotionEvent.ACTION_CANCEL) {
                    cancelKeyRepeat();
                    triggerKeyUpHaptic();
                    v.setBackgroundResource(R.drawable.bg_ax_keyboard_button);
                }
                return true;
            }
            if (TextUtils.equals("ctrl_transcribe_inject", tag)) {
                if (eventAction == MotionEvent.ACTION_DOWN) {
                    triggerKeyDownHaptic();
                    v.setBackgroundResource(R.drawable.bg_ax_keyboard_button_confirm);
                } else if (eventAction == MotionEvent.ACTION_UP) {
                    triggerKeyUpHaptic();
                    v.setBackgroundResource(R.drawable.bg_ax_keyboard_button_oneshot);
                    injectTranscribeText();
                } else if (eventAction == MotionEvent.ACTION_CANCEL) {
                    v.setBackgroundResource(R.drawable.bg_ax_keyboard_button_oneshot);
                }
                return true;
            }
            if (TextUtils.equals("ctrl_ime", tag)) {
                if (eventAction == MotionEvent.ACTION_UP) {
                    hide();
                    if (Game.instance != null) {
                        Game.instance.toggleKeyboard();
                    }
                }
                return true;
            }
            if (TextUtils.equals("ctrl_drag", tag)) {
                return handleDragTouch(v, event);
            }
            if (tag.startsWith("utf8:")) {
                return handleUtf8KeyTouch(v, eventAction, tag.substring(5));
            }
            if (tag.startsWith("pair:")) {
                return handleUtf8PairKeyTouch(v, eventAction, tag.substring(5));
            }

            int keyCode;
            try {
                keyCode = Integer.parseInt(tag);
            } catch (NumberFormatException ignored) {
                return false;
            }

            if (keyCode == KeyEvent.KEYCODE_DEL) {
                if (eventAction == MotionEvent.ACTION_DOWN || eventAction == MotionEvent.ACTION_POINTER_DOWN) {
                    if (transcribeBuffer.hasText()) {
                        swallowedTranscribeBackDown = true;
                        triggerKeyDownHaptic();
                        v.setBackgroundResource(R.drawable.bg_ax_keyboard_button_confirm);
                        handleTranscribeBackspace();
                        startTranscribeBackspaceRepeat();
                        return true;
                    }
                    swallowedTranscribeBackDown = false;
                } else if (eventAction == MotionEvent.ACTION_UP
                        || eventAction == MotionEvent.ACTION_POINTER_UP
                        || eventAction == MotionEvent.ACTION_CANCEL) {
                    if (swallowedTranscribeBackDown) {
                        swallowedTranscribeBackDown = false;
                        cancelKeyRepeat();
                        triggerKeyUpHaptic();
                        v.setBackgroundResource(R.drawable.bg_ax_keyboard_button);
                        return true;
                    }
                }
            }

            if (keyCode == KeyEvent.KEYCODE_ENTER) {
                if (eventAction == MotionEvent.ACTION_DOWN || eventAction == MotionEvent.ACTION_POINTER_DOWN) {
                    if (transcribeBuffer.hasText()) {
                        pendingInjectOnEnterUp = true;
                        triggerKeyDownHaptic();
                        v.setBackgroundResource(R.drawable.bg_ax_keyboard_button_confirm);
                        return true;
                    }
                    pendingInjectOnEnterUp = false;
                } else if (eventAction == MotionEvent.ACTION_UP || eventAction == MotionEvent.ACTION_POINTER_UP) {
                    if (pendingInjectOnEnterUp) {
                        pendingInjectOnEnterUp = false;
                        triggerKeyUpHaptic();
                        v.setBackgroundResource(R.drawable.bg_ax_keyboard_button);
                        injectTranscribeText();
                        return true;
                    }
                } else if (eventAction == MotionEvent.ACTION_CANCEL) {
                    if (pendingInjectOnEnterUp) {
                        pendingInjectOnEnterUp = false;
                        v.setBackgroundResource(R.drawable.bg_ax_keyboard_button);
                        return true;
                    }
                }
            }

            boolean _isModifierKey = isModifierKey(keyCode);
            boolean _isSpecialKey = isSpecialKey(keyCode);
            long now = System.currentTimeMillis();

            if (_isModifierKey) {
                return handleModifierTouch(v, eventAction, keyCode, now);
            }

            int keyAction;
            switch (eventAction) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_POINTER_DOWN:
                    if (!_isSpecialKey) {
                        showKeyPopup(v, keyCode);
                    }
                    keyAction = KeyEvent.ACTION_DOWN;
                    startKeyRepeatIfEligible(keyCode);
                    break;

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_POINTER_UP:
                case MotionEvent.ACTION_CANCEL:
                    cancelKeyRepeat();
                    handler.removeCallbacks(hidePopupRunnable);
                    handler.postDelayed(hidePopupRunnable, POPUP_DURATION_MS);
                    keyAction = KeyEvent.ACTION_UP;
                    break;

                default:
                    return false;
            }

            KeyEvent keyEvent = new KeyEvent(keyAction, keyCode);
            keyEvent.setSource(0);
            sendKeyEvent(keyEvent);

            if (keyAction == KeyEvent.ACTION_DOWN) {
                triggerKeyDownHaptic();
                v.setBackgroundResource(R.drawable.bg_ax_keyboard_button_confirm);
            } else {
                triggerKeyUpHaptic();
                v.setBackgroundResource(R.drawable.bg_ax_keyboard_button);
                releaseOneShotModifiers();
            }
            return true;
        };

        bindKeyListenersRecursive(keyboardView, touchListener);
    }

    private void bindKeyListenersRecursive(ViewGroup container, View.OnTouchListener touchListener) {
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            Object rawTag = child.getTag();
            if (rawTag instanceof String) {
                String keyTag = (String) rawTag;
                if (!TextUtils.equals("ctrl_row", keyTag)) {
                    child.setOnTouchListener(touchListener);
                    if (!keyTag.startsWith("ctrl_")
                            && !keyTag.startsWith("utf8:")
                            && !keyTag.startsWith("pair:")
                            && !TextUtils.equals("hide", keyTag)) {
                        try {
                            int keycode = Integer.parseInt(keyTag);
                            if (keycode >= KeyEvent.KEYCODE_0 && keycode <= KeyEvent.KEYCODE_9 && child instanceof TextView) {
                                digitKeyViews.put(keycode, (TextView) child);
                            }
                            if (isModifierKey(keycode)) {
                                modifierViews.put(keycode, child);
                                longClickRunnables.put(keycode, () -> {
                                    if (modifierTracker.onModifierLongPress(keycode)) {
                                        updateModifierVisual(keycode);
                                        if (prefConfig.enableKeyboardVibrate) {
                                            child.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                                        }
                                    }
                                });
                            }
                        } catch (NumberFormatException ignored) {
                        }
                    }
                    continue;
                }
            }
            if (child instanceof ViewGroup) {
                bindKeyListenersRecursive((ViewGroup) child, touchListener);
            }
        }
    }

    private void toggleKeysCollapsed() {
        ViewGroup.LayoutParams rawParams = keyboardView.getLayoutParams();
        boolean wasDockedAtBottom = false;
        if (rawParams instanceof FrameLayout.LayoutParams && frame_layout != null && frame_layout.getHeight() > 0) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) rawParams;
            int currentH = keyboardView.getHeight() > 0 ? keyboardView.getHeight() : lp.height;
            wasDockedAtBottom = (lp.topMargin + currentH) >= (getParentHeight() - dip2px(context, 8));
        }

        keysCollapsed = !keysCollapsed;
        updateCollapseUi();
        adjustKeyboardHeightForCollapsedState(wasDockedAtBottom);
    }

    private void adjustKeyboardHeightForCollapsedState(boolean dockToBottomIfWasBottom) {
        ViewGroup.LayoutParams rawParams = keyboardView.getLayoutParams();
        if (!(rawParams instanceof FrameLayout.LayoutParams)) {
            return;
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) rawParams;
        int parentW = getParentWidth();
        int parentH = getParentHeight();
        int kbW = lp.width == ViewGroup.LayoutParams.MATCH_PARENT
                ? parentW
                : (keyboardView.getWidth() > 0 ? keyboardView.getWidth() : Math.max(0, lp.width));

        boolean currentlyDockedAtBottom = dockToBottomIfWasBottom
                || (keyboardView.getHeight() > 0
                && (lp.topMargin + keyboardView.getHeight()) >= (parentH - dip2px(context, 8)));

        int targetH;
        if (keysCollapsed) {
            int wSpec = View.MeasureSpec.makeMeasureSpec(kbW > 0 ? kbW : parentW, View.MeasureSpec.EXACTLY);
            int hSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
            keyboardView.measure(wSpec, hSpec);
            targetH = Math.max(1, keyboardView.getMeasuredHeight());
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        } else {
            targetH = normalKeyboardHeight > 0 ? normalKeyboardHeight : dip2px(context, 200);
            lp.height = targetH;
        }

        if (currentlyDockedAtBottom) {
            lp.topMargin = Math.max(0, parentH - targetH);
        } else {
            lp.topMargin = Math.max(0, Math.min(lp.topMargin, Math.max(0, parentH - targetH)));
        }
        keyboardView.requestLayout();
    }

    private void toggleTranscribeLive() {
        if (transcribeActive || transcribeConnecting) {
            stopTranscribeLive();
            return;
        }
        if (prefConfig == null || !prefConfig.hasGeminiApiKey()) {
            updateTranscribeControlsVisibility();
            return;
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            if (context instanceof Activity) {
                ActivityCompat.requestPermissions(
                        (Activity) context,
                        new String[]{Manifest.permission.RECORD_AUDIO},
                        REQUEST_RECORD_AUDIO_PERMISSION
                );
            } else {
                Toast.makeText(context, R.string.transcribe_live_mic_permission_denied, Toast.LENGTH_SHORT).show();
            }
            return;
        }
        startTranscribeLiveSession();
    }

    public void onAudioPermissionResult(boolean granted) {
        if (!granted) {
            Toast.makeText(context, R.string.transcribe_live_mic_permission_denied, Toast.LENGTH_SHORT).show();
            return;
        }
        if (shown && prefConfig != null && prefConfig.hasGeminiApiKey()) {
            startTranscribeLiveSession();
        }
    }

    private void startTranscribeLiveSession() {
        if (prefConfig == null || !prefConfig.hasGeminiApiKey()) {
            return;
        }
        transcribeConnecting = true;
        transcribeActive = false;
        updateTranscribeBarUi();

        transcribeClient.start(prefConfig.geminiApiKey, new GeminiTranscribeLiveClient.Callback() {
            @Override
            public void onConnected() {
                handler.post(() -> {
                    transcribeConnecting = false;
                    transcribeActive = true;
                    updateTranscribeBarUi();
                });
            }

            @Override
            public void onInterimTranscription(@NonNull String text) {
                handler.post(() -> {
                    if (!transcribeActive && !transcribeConnecting) {
                        return;
                    }
                    transcribeBuffer.onInterim(text);
                    updateTranscribeBarUi();
                });
            }

            @Override
            public void onFinalTranscription(@NonNull String text) {
                handler.post(() -> {
                    if (!transcribeActive && !transcribeConnecting) {
                        return;
                    }
                    transcribeBuffer.onFinal(text);
                    updateTranscribeBarUi();
                });
            }

            @Override
            public void onError(@NonNull String message) {
                handler.post(() -> {
                    transcribeConnecting = false;
                    transcribeActive = false;
                    updateTranscribeBarUi();
                    Toast.makeText(
                            context,
                            context.getString(R.string.transcribe_live_error, message),
                            Toast.LENGTH_SHORT
                    ).show();
                });
            }

            @Override
            public void onClosed() {
                handler.post(() -> {
                    transcribeConnecting = false;
                    transcribeActive = false;
                    updateTranscribeBarUi();
                });
            }
        });
    }

    public void stopTranscribeLive() {
        transcribeConnecting = false;
        transcribeActive = false;
        lastInjectWasText = false;
        transcribeClient.stop();
        updateTranscribeBarUi();
    }

    private void handleTranscribeBackspace() {
        lastInjectWasText = false;
        if (transcribeBuffer.backspace()) {
            updateTranscribeBarUi();
        }
    }

    void injectTranscribeText() {
        String toSend = transcribeBuffer.consumeForInjection();
        updateTranscribeBarUi();
        if (toSend.isEmpty()) {
            if (lastInjectWasText) {
                lastInjectWasText = false;
                sendEnterKey();
            }
            return;
        }
        sendUtf8TextChunked(toSend);
        lastInjectWasText = true;
        releaseOneShotModifiers();
    }

    private void sendEnterKey() {
        KeyEvent down = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER);
        down.setSource(0);
        sendKeyEvent(down);
        KeyEvent up = new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER);
        up.setSource(0);
        sendKeyEvent(up);
    }

    public boolean isTranscribeBarOnlyVisible() {
        return shown && keysCollapsed && (transcribeActive || transcribeConnecting || transcribeBuffer.hasText());
    }

    public void openTranscribeBarOnly() {
        updateTranscribeControlsVisibility();
        keysCollapsed = true;
        updateCollapseUi();
        show();
        adjustKeyboardHeightForCollapsedState(true);
        if (!transcribeActive && !transcribeConnecting && prefConfig != null && prefConfig.hasGeminiApiKey()) {
            toggleTranscribeLive();
        }
        updateTranscribeBarUi();
        adjustKeyboardHeightForCollapsedState(true);
    }

    public void sendEnterOrInjectTranscribe() {
        if (transcribeBuffer.hasText()) {
            injectTranscribeText();
            return;
        }
        lastInjectWasText = false;
        sendEnterKey();
    }

    private void sendUtf8TextChunked(String text) {
        TextSender sender = textSenderOverride != null ? textSenderOverride : chunk -> {
            if (Game.instance != null && Game.instance.connected && Game.instance.conn != null) {
                Game.instance.conn.sendUtf8Text(chunk);
            }
        };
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
            sender.sendUtf8(new String(utf8, offset, end - offset, StandardCharsets.UTF_8));
            offset = end;
        }
    }

    private boolean handleDragTouch(View v, MotionEvent event) {
        ViewGroup.LayoutParams rawParams = keyboardView.getLayoutParams();
        if (!(rawParams instanceof FrameLayout.LayoutParams)) {
            return false;
        }
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) rawParams;

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragStartRawX = event.getRawX();
                dragStartRawY = event.getRawY();
                dragStartMarginLeft = params.leftMargin;
                dragStartMarginTop = params.topMargin;
                v.setBackgroundResource(R.drawable.bg_ax_keyboard_button_confirm);
                long now = System.currentTimeMillis();
                if (now - lastDragTapTime < 300) {
                    int parentW = getParentWidth();
                    int parentH = getParentHeight();
                    userDraggedPosition = false;
                    applyDefaultMargins(params, parentW, parentH);
                    dragStartMarginLeft = params.leftMargin;
                    dragStartMarginTop = params.topMargin;
                    keyboardView.setTranslationX(0f);
                    keyboardView.setTranslationY(0f);
                    keyboardView.requestLayout();
                    lastDragTapTime = 0;
                } else {
                    lastDragTapTime = now;
                }
                return true;

            case MotionEvent.ACTION_MOVE:
                float dx = event.getRawX() - dragStartRawX;
                float dy = event.getRawY() - dragStartRawY;
                int parentW = getParentWidth();
                int parentH = getParentHeight();
                int kbW = keyboardView.getWidth() > 0
                        ? keyboardView.getWidth()
                        : (params.width == ViewGroup.LayoutParams.MATCH_PARENT ? parentW : Math.max(0, params.width));
                int kbH = keyboardView.getHeight() > 0 ? keyboardView.getHeight() : Math.max(0, params.height);

                int newLeft;
                if (kbW >= parentW - 4) {
                    newLeft = 0;
                } else {
                    int maxLeft = Math.max(0, parentW - kbW);
                    newLeft = Math.max(0, Math.min(Math.round(dragStartMarginLeft + dx), maxLeft));
                }

                int maxTop = Math.max(0, parentH - kbH);
                int newTop = Math.max(0, Math.min(Math.round(dragStartMarginTop + dy), maxTop));

                userDraggedPosition = true;
                keyboardView.setTranslationX(0f);
                keyboardView.setTranslationY(0f);
                if (params.gravity != (Gravity.TOP | Gravity.START)
                        || params.leftMargin != newLeft
                        || params.topMargin != newTop) {
                    params.gravity = Gravity.TOP | Gravity.START;
                    params.leftMargin = newLeft;
                    params.topMargin = newTop;
                    params.rightMargin = 0;
                    params.bottomMargin = 0;
                    keyboardView.requestLayout();
                }
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                v.setBackgroundResource(R.drawable.bg_ax_keyboard_button);
                return true;

            default:
                return false;
        }
    }

    private int getParentWidth() {
        if (frame_layout != null && frame_layout.getWidth() > 0) {
            return frame_layout.getWidth();
        }
        return context.getResources().getDisplayMetrics().widthPixels;
    }

    private int getParentHeight() {
        if (frame_layout != null && frame_layout.getHeight() > 0) {
            return frame_layout.getHeight();
        }
        return context.getResources().getDisplayMetrics().heightPixels;
    }

    private Insets readRootSafeInsets() {
        if (frame_layout == null) {
            return Insets.NONE;
        }
        WindowInsetsCompat rootInsets = ViewCompat.getRootWindowInsets(frame_layout);
        if (rootInsets == null) {
            return Insets.NONE;
        }
        return rootInsets.getInsets(WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.systemBars());
    }

    private int computeDefaultLeftMargin(int kbWidth, int parentWidth, Insets safe) {
        if (kbWidth == ViewGroup.LayoutParams.MATCH_PARENT || kbWidth >= parentWidth - 4) {
            return 0;
        }
        switch (prefConfig.onscreenKeyboardAlignMode) {
            case "left":
                return 0;
            case "right":
                return Math.max(0, parentWidth - safe.right - kbWidth);
            case "center":
            default:
                return Math.max(0, (parentWidth - kbWidth) / 2);
        }
    }

    private void applyDefaultMargins(FrameLayout.LayoutParams params, int parentW, int parentH) {
        int resolvedW = params.width == ViewGroup.LayoutParams.MATCH_PARENT
                ? parentW
                : (keyboardView.getWidth() > 0 ? keyboardView.getWidth() : params.width);
        int resolvedH = keyboardView.getHeight() > 0 ? keyboardView.getHeight() : Math.max(0, params.height);
        Insets safe = readRootSafeInsets();
        params.gravity = Gravity.TOP | Gravity.START;
        params.leftMargin = computeDefaultLeftMargin(resolvedW, parentW, safe);
        params.topMargin = Math.max(0, parentH - resolvedH);
        params.rightMargin = 0;
        params.bottomMargin = 0;
    }

    private boolean handleUtf8KeyTouch(View v, int eventAction, String ch) {
        switch (eventAction) {
            case MotionEvent.ACTION_DOWN:
                triggerKeyDownHaptic();
                v.setBackgroundResource(R.drawable.bg_ax_keyboard_button_confirm);
                return true;

            case MotionEvent.ACTION_UP:
                triggerKeyUpHaptic();
                v.setBackgroundResource(R.drawable.bg_ax_keyboard_button);
                if (Game.instance != null && Game.instance.connected && Game.instance.conn != null) {
                    String toSend = isShiftActive() ? ch.toUpperCase(Locale.ROOT) : ch;
                    Game.instance.conn.sendUtf8Text(toSend);
                }
                releaseOneShotModifiers();
                return true;

            case MotionEvent.ACTION_CANCEL:
                v.setBackgroundResource(R.drawable.bg_ax_keyboard_button);
                return true;

            default:
                return false;
        }
    }

    private boolean handleUtf8PairKeyTouch(View v, int eventAction, String pair) {
        int sep = pair.indexOf('|');
        String normal = sep >= 0 ? pair.substring(0, sep) : pair;
        String shifted = sep >= 0 ? pair.substring(sep + 1) : normal.toUpperCase(Locale.ROOT);
        switch (eventAction) {
            case MotionEvent.ACTION_DOWN:
                triggerKeyDownHaptic();
                v.setBackgroundResource(R.drawable.bg_ax_keyboard_button_confirm);
                return true;

            case MotionEvent.ACTION_UP:
                triggerKeyUpHaptic();
                v.setBackgroundResource(R.drawable.bg_ax_keyboard_button);
                if (Game.instance != null && Game.instance.connected && Game.instance.conn != null) {
                    Game.instance.conn.sendUtf8Text(isShiftActive() ? shifted : normal);
                }
                releaseOneShotModifiers();
                return true;

            case MotionEvent.ACTION_CANCEL:
                v.setBackgroundResource(R.drawable.bg_ax_keyboard_button);
                return true;

            default:
                return false;
        }
    }

    private boolean handleModifierTouch(View v, int eventAction, int keyCode, long now) {
        Runnable longClick = longClickRunnables.get(keyCode);
        switch (eventAction) {
            case MotionEvent.ACTION_DOWN:
                boolean wasActive = modifierTracker.isActive(keyCode);
                modifierTracker.onModifierDown(keyCode, now);
                if (!wasActive) {
                    sendModifierKeyEvent(KeyEvent.ACTION_DOWN, keyCode);
                }
                if (longClick != null) {
                    handler.removeCallbacks(longClick);
                    handler.postDelayed(longClick, LONG_CLICK_LOCK_MS);
                }
                triggerKeyDownHaptic();
                v.setBackgroundResource(R.drawable.bg_ax_keyboard_button_confirm);
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (longClick != null) {
                    handler.removeCallbacks(longClick);
                }
                boolean keepHeld = modifierTracker.onModifierUp(keyCode, now);
                if (!keepHeld) {
                    sendModifierKeyEvent(KeyEvent.ACTION_UP, keyCode);
                }
                triggerKeyUpHaptic();
                updateModifierVisual(keyCode);
                return true;

            default:
                return false;
        }
    }

    private void releaseOneShotModifiers() {
        List<Integer> released = modifierTracker.onNonModifierKeyPressed();
        for (Integer modCode : released) {
            sendModifierKeyEvent(KeyEvent.ACTION_UP, modCode);
            updateModifierVisual(modCode);
        }
    }

    private void updateModifierVisual(int keyCode) {
        View view = modifierViews.get(keyCode);
        if (view == null) {
            return;
        }
        ModifierMode mode = modifierTracker.getMode(keyCode);
        if (mode == ModifierMode.LOCKED) {
            view.setBackgroundResource(R.drawable.bg_ax_keyboard_button_locked);
        } else if (mode == ModifierMode.ONE_SHOT) {
            view.setBackgroundResource(R.drawable.bg_ax_keyboard_button_oneshot);
        } else {
            view.setBackgroundResource(R.drawable.bg_ax_keyboard_button);
        }
        updateDigitKeyLabels();
    }

    private void updateDigitKeyLabels() {
        String[] labels;
        if (isAltGrActive()) {
            labels = DIGIT_LABELS_ALTGR;
        } else if (isShiftActive()) {
            labels = DIGIT_LABELS_SHIFT;
        } else {
            labels = DIGIT_LABELS_NORMAL;
        }
        for (int i = 0; i < DIGIT_KEYCODES.length; i++) {
            TextView keyView = digitKeyViews.get(DIGIT_KEYCODES[i]);
            if (keyView != null) {
                keyView.setText(labels[i]);
            }
        }
    }

    private void sendModifierKeyEvent(int action, int keyCode) {
        KeyEvent ev = new KeyEvent(action, keyCode);
        ev.setSource(0);
        sendKeyEvent(ev);
    }

    private void startTranscribeBackspaceRepeat() {
        cancelKeyRepeat();
        if (!transcribeBuffer.hasText()) {
            return;
        }
        activeRepeatRunnable = new Runnable() {
            @Override
            public void run() {
                if (!transcribeBuffer.hasText()) {
                    activeRepeatRunnable = null;
                    return;
                }
                handleTranscribeBackspace();
                triggerKeyDownHaptic();
                if (transcribeBuffer.hasText()) {
                    handler.postDelayed(this, REPEAT_INTERVAL_MS);
                } else {
                    activeRepeatRunnable = null;
                }
            }
        };
        handler.postDelayed(activeRepeatRunnable, REPEAT_INITIAL_DELAY_MS);
    }

    private void startKeyRepeatIfEligible(int keyCode) {
        cancelKeyRepeat();
        if (!REPEATABLE_KEY_CODES.contains(keyCode)) {
            return;
        }
        activeRepeatRunnable = new Runnable() {
            @Override
            public void run() {
                KeyEvent up = new KeyEvent(KeyEvent.ACTION_UP, keyCode);
                up.setSource(0);
                sendKeyEvent(up);

                KeyEvent down = new KeyEvent(KeyEvent.ACTION_DOWN, keyCode);
                down.setSource(0);
                sendKeyEvent(down);

                handler.postDelayed(this, REPEAT_INTERVAL_MS);
            }
        };
        handler.postDelayed(activeRepeatRunnable, REPEAT_INITIAL_DELAY_MS);
    }

    private void cancelKeyRepeat() {
        if (activeRepeatRunnable != null) {
            handler.removeCallbacks(activeRepeatRunnable);
            activeRepeatRunnable = null;
        }
    }

    private void showKeyPopup(View v, int keyCode) {
        String popupText;
        KeyEvent tempEvent = new KeyEvent(KeyEvent.ACTION_DOWN, keyCode);
        int unicodeChar = tempEvent.getUnicodeChar(0);

        if (unicodeChar != 0) {
            popupText = String.valueOf((char) unicodeChar);
        } else {
            popupText = KeyEvent.keyCodeToString(keyCode).replace("KEYCODE_", "");
        }

        keyPopupText.setText(popupText);
        keyPopupText.measure(
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        );

        int popupWidth = keyPopupText.getMeasuredWidth();
        int[] location = new int[2];
        v.getLocationInWindow(location);
        int x = location[0] + (v.getWidth() - popupWidth) / 2;
        int y = Math.max(0, (int) (location[1] - v.getHeight() * 1.4));

        keyPopup.update(x, y, popupWidth, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (keyPopup.isShowing()) {
            keyPopup.update(x, y, popupWidth, ViewGroup.LayoutParams.WRAP_CONTENT);
        } else {
            keyPopup.showAtLocation(v, Gravity.NO_GRAVITY, x, y);
        }
    }

    private void triggerKeyDownHaptic() {
        if (prefConfig.enableKeyboardVibrate) {
            keyboardView.performHapticFeedback(
                    HapticFeedbackConstants.VIRTUAL_KEY,
                    HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING |
                            HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
            );
        }
    }

    private void triggerKeyUpHaptic() {
        if (prefConfig.enableKeyboardVibrate) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                keyboardView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY_RELEASE);
            } else {
                keyboardView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            }
        }
    }

    private void initKeyPopup() {
        keyPopupText = new TextView(context);
        keyPopupText.setBackgroundResource(R.drawable.key_popup_background);
        keyPopupText.setTextColor(Color.WHITE);
        keyPopupText.setTextSize(32);
        keyPopupText.setGravity(Gravity.CENTER);
        keyPopupText.setPadding(24, 16, 24, 16);

        keyPopup = new PopupWindow(
                keyPopupText,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );

        hidePopupRunnable = () -> keyPopup.dismiss();
    }

    public boolean isKeyboardVisible() {
        return keyboardView.getVisibility() == View.VISIBLE;
    }

    public void hide(boolean temporary) {
        cancelKeyRepeat();
        if (prefConfig.enableKeyboardVibrate) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                keyboardView.performHapticFeedback(HapticFeedbackConstants.REJECT);
            } else {
                keyboardView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
        }
        for (Integer modCode : new ArrayList<>(modifierViews.keySet())) {
            if (modifierTracker.isActive(modCode)) {
                sendModifierKeyEvent(KeyEvent.ACTION_UP, modCode);
            }
        }
        modifierTracker.resetAll();
        for (Integer modCode : modifierViews.keySet()) {
            updateModifierVisual(modCode);
        }
        stopTranscribeLive();
        keyboardView.setVisibility(View.GONE);
        if (!temporary) {
            shown = false;
        }

        if (viewCallbacks != null) {
            viewCallbacks.onKeyboardControllerVisibilityChange(false);
        }
    }

    public void hide() {
        hide(false);
    }

    public void show() {
        updateTranscribeControlsVisibility();
        keyboardView.setVisibility(View.VISIBLE);
        shown = true;
        if (viewCallbacks != null) {
            viewCallbacks.onKeyboardControllerVisibilityChange(true);
        }
    }

    public void toggleVisibility() {
        if (keyboardView.getVisibility() == View.VISIBLE) {
            hide();
        } else {
            show();
        }
    }

    public void refreshLayout() {
        if (initialPositionListener != null) {
            frame_layout.removeOnLayoutChangeListener(initialPositionListener);
            initialPositionListener = null;
        }
        frame_layout.removeView(keyboardView);
        frame_layout.setClipChildren(false);
        frame_layout.setClipToPadding(false);

        int height;
        int width;
        if (prefConfig.onscreenKeyboardAutoFitDisabled) {
            height = dip2px(context, prefConfig.onscreenKeyboardHeight);
            int widthPreference = prefConfig.onscreenKeyboardWidth;
            width = widthPreference == 1000 ? ViewGroup.LayoutParams.MATCH_PARENT : dip2px(context, widthPreference);
        } else {
            DisplayMetrics screen = context.getResources().getDisplayMetrics();
            width = ViewGroup.LayoutParams.MATCH_PARENT;
            height = (int) (screen.heightPixels * 0.5);
        }
        normalKeyboardHeight = height;
        keysCollapsed = false;
        updateCollapseUi();
        updateTranscribeControlsVisibility();
        updateTranscribeBarUi();

        int parentW = getParentWidth();
        int parentH = getParentHeight();
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(width, height);
        userDraggedPosition = false;
        applyDefaultMargins(params, parentW, parentH);

        keyboardView.setTranslationX(0f);
        keyboardView.setTranslationY(0f);
        keyboardView.setAlpha(prefConfig.oscKeyboardOpacity / 100f);

        final int basePad = dip2px(context, 3);
        Insets safe = readRootSafeInsets();
        if (width == ViewGroup.LayoutParams.MATCH_PARENT) {
            keyboardView.setPadding(basePad, basePad, basePad + safe.right, basePad);
        } else {
            keyboardView.setPadding(basePad, basePad, basePad, basePad);
        }

        frame_layout.addView(keyboardView, params);

        if (frame_layout.getHeight() <= 0 || frame_layout.getWidth() <= 0) {
            initialPositionListener = new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                           int oldLeft, int oldTop, int oldRight, int oldBottom) {
                    int w = right - left;
                    int h = bottom - top;
                    if (w <= 0 || h <= 0) {
                        return;
                    }
                    v.removeOnLayoutChangeListener(this);
                    if (initialPositionListener == this) {
                        initialPositionListener = null;
                    }
                    if (userDraggedPosition) {
                        return;
                    }
                    ViewGroup.LayoutParams rawLp = keyboardView.getLayoutParams();
                    if (rawLp instanceof FrameLayout.LayoutParams) {
                        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) rawLp;
                        applyDefaultMargins(lp, w, h);
                        if (lp.width == ViewGroup.LayoutParams.MATCH_PARENT) {
                            Insets postSafe = readRootSafeInsets();
                            keyboardView.setPadding(basePad, basePad, basePad + postSafe.right, basePad);
                        }
                        keyboardView.post(keyboardView::requestLayout);
                    }
                }
            };
            frame_layout.addOnLayoutChangeListener(initialPositionListener);
        }
    }

    public int dip2px(Context context, float dpValue) {
        final float scale = context.getResources().getDisplayMetrics().density;
        return (int) (dpValue * scale + 0.5f);
    }

    public void sendKeyEvent(KeyEvent keyEvent) {
        if (Game.instance == null || !Game.instance.connected) {
            return;
        }
        if (keyEvent.getSource() == 1) {
            Game.instance.mouseButtonEvent(keyEvent.getKeyCode(), KeyEvent.ACTION_DOWN == keyEvent.getAction());
        } else {
            Game.instance.onKey(null, keyEvent.getKeyCode(), keyEvent);
        }
    }

    public interface ViewCallbacks {
        void onKeyboardControllerVisibilityChange(boolean visible);
    }
}
