package com.limelight.ui;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;

import com.limelight.R;
import com.limelight.binding.input.KeyboardTranslator;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.profiles.ProfilesManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Right-edge quick access tab with expandable customizable shortcuts, lock/unlock state,
 * and long-press vertical repositioning.
 */
public class EdgeQuickMenuController {
    public static final String ITEM_MULTI_TOUCH = "multi_touch";
    public static final String ITEM_ABSOLUTE_TOUCH = "absolute_touch";
    public static final String ITEM_TRACKPAD_NATURAL = "trackpad_natural";
    public static final String ITEM_TRACKPAD_GAMING = "trackpad_gaming";
    public static final String ITEM_KEYBOARD = "keyboard";
    public static final String ITEM_VOICE_BAR = "voice_bar";
    public static final String ITEM_ENTER = "enter";
    public static final String ITEM_ZOOM = "zoom";
    public static final String ITEM_HUD = "hud";

    static final String[] ALL_ITEM_KEYS = {
            ITEM_MULTI_TOUCH,
            ITEM_ABSOLUTE_TOUCH,
            ITEM_TRACKPAD_NATURAL,
            ITEM_TRACKPAD_GAMING,
            ITEM_KEYBOARD,
            ITEM_VOICE_BAR,
            ITEM_ENTER,
            ITEM_ZOOM,
            ITEM_HUD
    };

    private static final int[] ALL_ITEM_LABELS = {
            R.string.edge_menu_multi_touch,
            R.string.edge_menu_absolute_touch,
            R.string.edge_menu_trackpad_natural,
            R.string.edge_menu_trackpad_gaming,
            R.string.edge_menu_keyboard,
            R.string.edge_menu_voice_bar,
            R.string.edge_menu_enter,
            R.string.edge_menu_zoom,
            R.string.edge_menu_hud
    };

    static final class KeyComboPreset {
        final String key;
        final String label;
        final short[] vkCodes;

        KeyComboPreset(String key, String label, short[] vkCodes) {
            this.key = key;
            this.label = label;
            this.vkCodes = vkCodes;
        }
    }

    static final KeyComboPreset[] ALL_COMBO_PRESETS = {
            new KeyComboPreset("alt_enter", "Alt + Enter", new short[]{KeyboardTranslator.VK_LMENU, KeyboardTranslator.VK_RETURN}),
            new KeyComboPreset("ctrl_c", "Ctrl + C", new short[]{KeyboardTranslator.VK_LCONTROL, KeyboardTranslator.VK_C}),
            new KeyComboPreset("ctrl_v", "Ctrl + V", new short[]{KeyboardTranslator.VK_LCONTROL, KeyboardTranslator.VK_V}),
            new KeyComboPreset("ctrl_x", "Ctrl + X", new short[]{KeyboardTranslator.VK_LCONTROL, KeyboardTranslator.VK_X}),
            new KeyComboPreset("ctrl_z", "Ctrl + Z", new short[]{KeyboardTranslator.VK_LCONTROL, KeyboardTranslator.VK_Z}),
            new KeyComboPreset("ctrl_a", "Ctrl + A", new short[]{KeyboardTranslator.VK_LCONTROL, KeyboardTranslator.VK_A}),
            new KeyComboPreset("ctrl_s", "Ctrl + S", new short[]{KeyboardTranslator.VK_LCONTROL, KeyboardTranslator.VK_S}),
            new KeyComboPreset("alt_tab", "Alt + Tab", new short[]{KeyboardTranslator.VK_LMENU, KeyboardTranslator.VK_TAB}),
            new KeyComboPreset("alt_f4", "Alt + F4", new short[]{KeyboardTranslator.VK_LMENU, KeyboardTranslator.VK_F4}),
            new KeyComboPreset("win_d", "Win + D", new short[]{KeyboardTranslator.VK_LWIN, KeyboardTranslator.VK_D}),
            new KeyComboPreset("ctrl_shift_esc", "Ctrl + Shift + Esc", new short[]{KeyboardTranslator.VK_LCONTROL, KeyboardTranslator.VK_LSHIFT, KeyboardTranslator.VK_ESCAPE}),
            new KeyComboPreset("f11", "F11", new short[]{KeyboardTranslator.VK_F11}),
            new KeyComboPreset("esc", "Esc", new short[]{KeyboardTranslator.VK_ESCAPE}),
            new KeyComboPreset("win", "Win", new short[]{KeyboardTranslator.VK_LWIN})
    };

    public static String[] getComboPresetKeys() {
        String[] keys = new String[ALL_COMBO_PRESETS.length];
        for (int i = 0; i < ALL_COMBO_PRESETS.length; i++) {
            keys[i] = ALL_COMBO_PRESETS[i].key;
        }
        return keys;
    }

    public static String[] getComboPresetLabels() {
        String[] labels = new String[ALL_COMBO_PRESETS.length];
        for (int i = 0; i < ALL_COMBO_PRESETS.length; i++) {
            labels[i] = ALL_COMBO_PRESETS[i].label;
        }
        return labels;
    }

    private static final long LONG_PRESS_DRAG_MS = 280;
    private static final int MAX_ROWS_PER_COLUMN_CAP = 5;

    public interface Callbacks {
        void onSelectMouseMode(int mode);
        int getCurrentMouseMode();
        void onToggleNativeKeyboard();
        void onToggleVoiceBar();
        void onSendEnterOrInject();
        void onToggleZoomMode();
        boolean isZoomModeEnabled();
        void onToggleHud();
        boolean isHudEnabled();
        void onSendKeyCombo(short[] keys);
    }

    private final Context context;
    private final FrameLayout parentLayout;
    private final PreferenceConfiguration prefConfig;
    private final Callbacks callbacks;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final int touchSlop;

    private final LinearLayout rootView;
    private final LinearLayout panelView;
    private final ImageView handleView;

    private final ImageButton btnMultiTouch;
    private final ImageButton btnAbsoluteTouch;
    private final ImageButton btnTrackpadNatural;
    private final ImageButton btnTrackpadGaming;
    private final ImageButton btnKeyboard;
    private final ImageButton btnVoiceBar;
    private final ImageButton btnEnter;
    private final ImageButton btnZoom;
    private final ImageButton btnHud;
    private final ImageButton btnLock;
    private final ImageButton btnCustomize;
    private final ImageButton btnToggleCombos;
    private final LinearLayout comboContainer;
    private Toast activeToast;

    private boolean expanded = false;
    private boolean dragging = false;
    private boolean longPressArmed = false;
    private float dragStartRawX;
    private float dragStartRawY;
    private int dragStartTopMargin;

    private boolean comboDragging = false;
    private boolean comboLongPressArmed = false;
    private float comboDragStartRawX;
    private float comboDragStartRawY;
    private int comboDragStartLeft;
    private int comboDragStartTop;

    private final Runnable enterDragModeRunnable = new Runnable() {
        @Override
        public void run() {
            if (!longPressArmed || prefConfig.edgeQuickMenuLocked) {
                return;
            }
            dragging = true;
            handleView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        }
    };

    private final Runnable enterComboDragModeRunnable = new Runnable() {
        @Override
        public void run() {
            if (!comboLongPressArmed || prefConfig.edgeQuickMenuLocked || comboContainer == null) {
                return;
            }
            comboDragging = true;
            comboContainer.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        }
    };

    public EdgeQuickMenuController(@NonNull Context context,
                                   @NonNull FrameLayout parentLayout,
                                   @NonNull PreferenceConfiguration prefConfig,
                                   @NonNull Callbacks callbacks) {
        this.context = context;
        this.parentLayout = parentLayout;
        this.prefConfig = prefConfig;
        this.callbacks = callbacks;
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();

        this.rootView = parentLayout.findViewById(R.id.edgeQuickMenuRoot);
        this.panelView = parentLayout.findViewById(R.id.edgeQuickMenuPanel);
        this.handleView = parentLayout.findViewById(R.id.edgeQuickMenuHandle);

        this.btnMultiTouch = parentLayout.findViewById(R.id.edgeBtnMultiTouch);
        this.btnAbsoluteTouch = parentLayout.findViewById(R.id.edgeBtnAbsoluteTouch);
        this.btnTrackpadNatural = parentLayout.findViewById(R.id.edgeBtnTrackpadNatural);
        this.btnTrackpadGaming = parentLayout.findViewById(R.id.edgeBtnTrackpadGaming);
        this.btnKeyboard = parentLayout.findViewById(R.id.edgeBtnKeyboard);
        this.btnVoiceBar = parentLayout.findViewById(R.id.edgeBtnVoiceBar);
        this.btnEnter = parentLayout.findViewById(R.id.edgeBtnEnter);
        this.btnZoom = parentLayout.findViewById(R.id.edgeBtnZoom);
        this.btnHud = parentLayout.findViewById(R.id.edgeBtnHud);
        this.btnLock = parentLayout.findViewById(R.id.edgeBtnLock);
        this.btnCustomize = parentLayout.findViewById(R.id.edgeBtnCustomize);
        this.btnToggleCombos = parentLayout.findViewById(R.id.edgeBtnToggleCombos);
        this.comboContainer = parentLayout.findViewById(R.id.edgeComboContainer);

        initListeners();
        applyVisibilityAndItems();
        refreshActiveStates();
        parentLayout.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if ((b - t) != (ob - ot) || (r - l) != (or - ol)) {
                applySavedVerticalPosition();
                applyComboVisibilityAndPosition();
            }
        });
        applySavedVerticalPosition();
        handler.post(this::applySavedVerticalPosition);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void initListeners() {
        handleView.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragStartRawX = event.getRawX();
                    dragStartRawY = event.getRawY();
                    FrameLayout.LayoutParams lp = getRootLayoutParams();
                    dragStartTopMargin = lp != null ? lp.topMargin : 0;
                    dragging = false;
                    longPressArmed = !prefConfig.edgeQuickMenuLocked;
                    handler.removeCallbacks(enterDragModeRunnable);
                    if (longPressArmed) {
                        handler.postDelayed(enterDragModeRunnable, LONG_PRESS_DRAG_MS);
                    }
                    return true;

                case MotionEvent.ACTION_MOVE:
                    if (!dragging) {
                        float dx = Math.abs(event.getRawX() - dragStartRawX);
                        float dy = Math.abs(event.getRawY() - dragStartRawY);
                        if (dx > touchSlop || dy > touchSlop) {
                            longPressArmed = false;
                            handler.removeCallbacks(enterDragModeRunnable);
                        }
                        return true;
                    }
                    float deltaY = event.getRawY() - dragStartRawY;
                    moveVerticallyTo(Math.round(dragStartTopMargin + deltaY));
                    return true;

                case MotionEvent.ACTION_UP:
                    handler.removeCallbacks(enterDragModeRunnable);
                    longPressArmed = false;
                    if (dragging) {
                        dragging = false;
                        persistVerticalPosition();
                    } else {
                        toggleExpanded();
                    }
                    return true;

                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(enterDragModeRunnable);
                    longPressArmed = false;
                    if (dragging) {
                        dragging = false;
                        persistVerticalPosition();
                    }
                    return true;

                default:
                    return false;
            }
        });

        btnMultiTouch.setOnClickListener(v -> {
            callbacks.onSelectMouseMode(0);
            refreshActiveStates();
            showSelectionToast(R.string.edge_menu_multi_touch);
            collapse();
        });
        btnAbsoluteTouch.setOnClickListener(v -> {
            callbacks.onSelectMouseMode(1);
            refreshActiveStates();
            showSelectionToast(R.string.edge_menu_absolute_touch);
            collapse();
        });
        btnTrackpadNatural.setOnClickListener(v -> {
            callbacks.onSelectMouseMode(2);
            refreshActiveStates();
            showSelectionToast(R.string.edge_menu_trackpad_natural);
            collapse();
        });
        btnTrackpadGaming.setOnClickListener(v -> {
            callbacks.onSelectMouseMode(3);
            refreshActiveStates();
            showSelectionToast(R.string.edge_menu_trackpad_gaming);
            collapse();
        });
        btnKeyboard.setOnClickListener(v -> {
            collapse();
            showSelectionToast(R.string.edge_menu_keyboard);
            callbacks.onToggleNativeKeyboard();
        });
        btnVoiceBar.setOnClickListener(v -> {
            collapse();
            showSelectionToast(R.string.edge_menu_voice_bar);
            callbacks.onToggleVoiceBar();
        });
        btnEnter.setOnClickListener(v -> {
            callbacks.onSendEnterOrInject();
            showSelectionToast(R.string.edge_menu_enter);
            collapse();
        });
        btnZoom.setOnClickListener(v -> {
            callbacks.onToggleZoomMode();
            refreshActiveStates();
            showSelectionToast(R.string.edge_menu_zoom);
            collapse();
        });
        btnHud.setOnClickListener(v -> {
            callbacks.onToggleHud();
            refreshActiveStates();
            showSelectionToast(R.string.edge_menu_hud);
            collapse();
        });
        btnLock.setOnClickListener(v -> toggleLocked());
        btnCustomize.setOnClickListener(v -> showCustomizeDialog());
        if (btnToggleCombos != null) {
            btnToggleCombos.setOnClickListener(v -> toggleCombosVisible());
        }
    }

    private void showSelectionToast(int labelResId) {
        showSelectionToast(context.getString(labelResId));
    }

    private void showSelectionToast(CharSequence text) {
        if (activeToast != null) {
            activeToast.cancel();
        }
        activeToast = Toast.makeText(context, text, Toast.LENGTH_SHORT);
        activeToast.show();
    }

    public boolean isVisible() {
        return rootView.getVisibility() == View.VISIBLE;
    }

    public boolean isExpanded() {
        return expanded;
    }

    public void setVisible(boolean visible) {
        prefConfig.showEdgeQuickMenu = visible;
        if (!visible) {
            collapse();
        }
        rootView.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (visible) {
            applyVisibilityAndItems();
            refreshActiveStates();
            applySavedVerticalPosition();
            handler.post(this::applySavedVerticalPosition);
        }
    }

    public void toggleExpanded() {
        if (expanded) {
            collapse();
        } else {
            expanded = true;
            applyVisibilityAndItems();
            refreshActiveStates();
            panelView.setVisibility(View.VISIBLE);
            updateChevronIcon();
            applyCenteredOrClampedPosition();
            applyComboVisibilityAndPosition();
            handler.post(() -> {
                applyCenteredOrClampedPosition();
                applyComboVisibilityAndPosition();
            });
        }
    }

    public void collapse() {
        expanded = false;
        panelView.setVisibility(View.GONE);
        if (comboContainer != null) {
            comboContainer.setVisibility(View.GONE);
        }
        updateChevronIcon();
        applySavedVerticalPosition();
        handler.post(this::applySavedVerticalPosition);
    }

    int getColumnCount() {
        return panelView.getChildCount();
    }

    private boolean isLeftSide() {
        return "left".equals(prefConfig.edgeQuickMenuSide);
    }

    private int getHorizontalGravity() {
        return isLeftSide() ? Gravity.START : Gravity.END;
    }

    private void updateChevronIcon() {
        boolean left = isLeftSide();
        if (left) {
            handleView.setImageResource(expanded ? R.drawable.ic_edge_chevron_left : R.drawable.ic_edge_chevron_right);
        } else {
            handleView.setImageResource(expanded ? R.drawable.ic_edge_chevron_right : R.drawable.ic_edge_chevron_left);
        }
    }

    private void applySideAndOpacity() {
        boolean left = isLeftSide();
        int desiredFirstId = left ? handleView.getId() : panelView.getId();
        if (rootView.getChildCount() >= 2 && rootView.getChildAt(0).getId() != desiredFirstId) {
            rootView.removeAllViews();
            if (left) {
                rootView.addView(handleView);
                rootView.addView(panelView);
            } else {
                rootView.addView(panelView);
                rootView.addView(handleView);
            }
        }

        if (panelView.getLayoutParams() instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams panelLp = (LinearLayout.LayoutParams) panelView.getLayoutParams();
            int gapPx = Math.round(6 * context.getResources().getDisplayMetrics().density);
            panelLp.setMarginStart(left ? gapPx : 0);
            panelLp.setMarginEnd(left ? 0 : gapPx);
            panelView.setLayoutParams(panelLp);
        }

        handleView.setBackgroundResource(left ? R.drawable.bg_edge_menu_handle_left : R.drawable.bg_edge_menu_handle);
        float alpha = Math.max(0.1f, Math.min(1f, prefConfig.edgeQuickMenuOpacity / 100f));
        handleView.setAlpha(alpha);
        updateChevronIcon();

        FrameLayout.LayoutParams rootLp = getRootLayoutParams();
        if (rootLp != null) {
            rootLp.gravity = Gravity.TOP | getHorizontalGravity();
            rootView.setLayoutParams(rootLp);
        }
    }

    public void refreshActiveStates() {
        int currentMode = callbacks.getCurrentMouseMode();
        setItemActive(btnMultiTouch, currentMode == 0);
        setItemActive(btnAbsoluteTouch, currentMode == 1 || currentMode == 5);
        setItemActive(btnTrackpadNatural, currentMode == 2);
        setItemActive(btnTrackpadGaming, currentMode == 3);
        setItemActive(btnZoom, callbacks.isZoomModeEnabled());
        setItemActive(btnHud, callbacks.isHudEnabled());

        btnLock.setImageResource(prefConfig.edgeQuickMenuLocked ? R.drawable.ic_lock : R.drawable.ic_unlock);
        btnLock.setContentDescription(context.getString(
                prefConfig.edgeQuickMenuLocked ? R.string.edge_menu_locked : R.string.edge_menu_unlocked
        ));
        setItemActive(btnLock, !prefConfig.edgeQuickMenuLocked);
        if (btnToggleCombos != null) {
            setItemActive(btnToggleCombos, !prefConfig.edgeComboVisible);
            btnToggleCombos.setAlpha(prefConfig.edgeComboVisible ? 1f : 0.65f);
        }
    }

    public void applyVisibilityAndItems() {
        rootView.setVisibility(prefConfig.showEdgeQuickMenu ? View.VISIBLE : View.GONE);
        applySideAndOpacity();
        Set<String> enabled = parseEnabledItems(prefConfig.edgeQuickMenuItems);
        btnMultiTouch.setVisibility(enabled.contains(ITEM_MULTI_TOUCH) ? View.VISIBLE : View.GONE);
        btnAbsoluteTouch.setVisibility(enabled.contains(ITEM_ABSOLUTE_TOUCH) ? View.VISIBLE : View.GONE);
        btnTrackpadNatural.setVisibility(enabled.contains(ITEM_TRACKPAD_NATURAL) ? View.VISIBLE : View.GONE);
        btnTrackpadGaming.setVisibility(enabled.contains(ITEM_TRACKPAD_GAMING) ? View.VISIBLE : View.GONE);
        btnKeyboard.setVisibility(enabled.contains(ITEM_KEYBOARD) ? View.VISIBLE : View.GONE);
        btnVoiceBar.setVisibility(
                enabled.contains(ITEM_VOICE_BAR) && prefConfig.hasGeminiApiKey() ? View.VISIBLE : View.GONE
        );
        btnEnter.setVisibility(enabled.contains(ITEM_ENTER) ? View.VISIBLE : View.GONE);
        btnZoom.setVisibility(enabled.contains(ITEM_ZOOM) ? View.VISIBLE : View.GONE);
        btnHud.setVisibility(enabled.contains(ITEM_HUD) ? View.VISIBLE : View.GONE);
        rebuildPanelColumns();
        rebuildComboButtons();
        applyComboVisibilityAndPosition();
    }

    private void rebuildPanelColumns() {
        List<ImageButton> visibleItems = new ArrayList<>();
        ImageButton[] ordered = btnToggleCombos != null
                ? new ImageButton[]{
                btnMultiTouch, btnAbsoluteTouch, btnTrackpadNatural, btnTrackpadGaming,
                btnKeyboard, btnVoiceBar, btnEnter, btnZoom, btnHud, btnLock, btnCustomize, btnToggleCombos
        }
                : new ImageButton[]{
                btnMultiTouch, btnAbsoluteTouch, btnTrackpadNatural, btnTrackpadGaming,
                btnKeyboard, btnVoiceBar, btnEnter, btnZoom, btnHud, btnLock, btnCustomize
        };
        for (ImageButton btn : ordered) {
            if (btn.getVisibility() == View.VISIBLE) {
                visibleItems.add(btn);
            }
            if (btn.getParent() instanceof ViewGroup) {
                ((ViewGroup) btn.getParent()).removeView(btn);
            }
        }

        panelView.removeAllViews();
        panelView.setOrientation(LinearLayout.HORIZONTAL);

        int densityPx = Math.max(1, Math.round(context.getResources().getDisplayMetrics().density));
        int btnSizePx = 36 * densityPx;
        int gapPx = 4 * densityPx;
        int verticalPadPx = 12 * densityPx;
        int safeMarginPx = 16 * densityPx;
        int parentH = parentLayout.getHeight() > 0
                ? parentLayout.getHeight()
                : context.getResources().getDisplayMetrics().heightPixels;

        int maxRows = computeMaxRowsPerColumn(parentH, btnSizePx, gapPx, verticalPadPx + safeMarginPx);
        int totalItems = visibleItems.size();
        if (totalItems == 0) {
            return;
        }
        int numCols = (totalItems + maxRows - 1) / maxRows;
        int rowsPerCol = (totalItems + numCols - 1) / numCols;

        for (int col = 0; col < numCols; col++) {
            LinearLayout column = new LinearLayout(context);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            if (col < numCols - 1) {
                colLp.setMarginEnd(gapPx);
            }
            column.setLayoutParams(colLp);

            int start = col * rowsPerCol;
            int end = Math.min(totalItems, start + rowsPerCol);
            for (int i = start; i < end; i++) {
                ImageButton btn = visibleItems.get(i);
                LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(btnSizePx, btnSizePx);
                btnLp.bottomMargin = (i < end - 1) ? gapPx : 0;
                btn.setLayoutParams(btnLp);
                column.addView(btn);
            }
            panelView.addView(column);
        }
    }

    static int computeMaxRowsPerColumn(int parentHeightPx, int itemSizePx, int gapPx, int reservedHeightPx) {
        int available = Math.max(itemSizePx, parentHeightPx - reservedHeightPx);
        int step = Math.max(1, itemSizePx + gapPx);
        int fitRows = Math.max(1, (available + gapPx) / step);
        return Math.min(MAX_ROWS_PER_COLUMN_CAP, fitRows);
    }

    private void toggleLocked() {
        prefConfig.edgeQuickMenuLocked = !prefConfig.edgeQuickMenuLocked;
        savePreference(editor -> editor.putBoolean(
                PreferenceConfiguration.CHECKBOX_EDGE_QUICK_MENU_LOCKED,
                prefConfig.edgeQuickMenuLocked
        ));
        refreshActiveStates();
        Toast.makeText(
                context,
                prefConfig.edgeQuickMenuLocked ? R.string.edge_menu_locked : R.string.edge_menu_unlocked,
                Toast.LENGTH_SHORT
        ).show();
    }

    private void toggleCombosVisible() {
        prefConfig.edgeComboVisible = !prefConfig.edgeComboVisible;
        savePreference(editor -> editor.putBoolean(
                PreferenceConfiguration.CHECKBOX_EDGE_COMBO_VISIBLE,
                prefConfig.edgeComboVisible
        ));
        refreshActiveStates();
        applyComboVisibilityAndPosition();
        showSelectionToast(prefConfig.edgeComboVisible ? R.string.edge_combo_shown : R.string.edge_combo_hidden);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void rebuildComboButtons() {
        if (comboContainer == null) {
            return;
        }
        comboContainer.removeAllViews();
        boolean vertical = "right".equals(prefConfig.edgeComboPosition);
        comboContainer.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        comboContainer.setBackground(null);

        Set<String> enabled = parseEnabledCombos(prefConfig.edgeComboItems);
        float density = context.getResources().getDisplayMetrics().density;
        int padH = Math.round(10 * density);
        int padV = Math.round(6 * density);
        int gap = Math.round(6 * density);

        for (KeyComboPreset preset : ALL_COMBO_PRESETS) {
            if (!enabled.contains(preset.key)) {
                continue;
            }
            TextView pill = new TextView(context);
            pill.setText(preset.label);
            pill.setTextColor(0xFFF1F5F9);
            pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            pill.setGravity(Gravity.CENTER);
            pill.setBackgroundResource(R.drawable.bg_edge_combo_pill);
            pill.setPadding(padH, padV, padH, padV);
            pill.setSingleLine(true);
            pill.setTag(preset.key);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            if (vertical) {
                lp.bottomMargin = gap;
            } else {
                lp.setMarginEnd(gap);
            }
            pill.setLayoutParams(lp);

            pill.setOnTouchListener((v, event) -> handleComboPillTouch(preset, event));
            comboContainer.addView(pill);
        }
    }

    private boolean handleComboPillTouch(KeyComboPreset preset, MotionEvent event) {
        if (comboContainer == null) {
            return false;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                comboDragStartRawX = event.getRawX();
                comboDragStartRawY = event.getRawY();
                FrameLayout.LayoutParams lp = getComboLayoutParams();
                comboDragStartLeft = lp != null ? lp.leftMargin : 0;
                comboDragStartTop = lp != null ? lp.topMargin : 0;
                comboDragging = false;
                comboLongPressArmed = !prefConfig.edgeQuickMenuLocked;
                handler.removeCallbacks(enterComboDragModeRunnable);
                if (comboLongPressArmed) {
                    handler.postDelayed(enterComboDragModeRunnable, LONG_PRESS_DRAG_MS);
                }
                return true;

            case MotionEvent.ACTION_MOVE:
                if (!comboDragging) {
                    float dx = Math.abs(event.getRawX() - comboDragStartRawX);
                    float dy = Math.abs(event.getRawY() - comboDragStartRawY);
                    if (dx > touchSlop || dy > touchSlop) {
                        comboLongPressArmed = false;
                        handler.removeCallbacks(enterComboDragModeRunnable);
                    }
                    return true;
                }
                moveComboContainerTo(
                        Math.round(comboDragStartLeft + (event.getRawX() - comboDragStartRawX)),
                        Math.round(comboDragStartTop + (event.getRawY() - comboDragStartRawY))
                );
                return true;

            case MotionEvent.ACTION_UP:
                handler.removeCallbacks(enterComboDragModeRunnable);
                comboLongPressArmed = false;
                if (comboDragging) {
                    comboDragging = false;
                    persistComboPosition();
                } else {
                    callbacks.onSendKeyCombo(preset.vkCodes);
                    showSelectionToast(preset.label);
                    collapse();
                }
                return true;

            case MotionEvent.ACTION_CANCEL:
                handler.removeCallbacks(enterComboDragModeRunnable);
                comboLongPressArmed = false;
                if (comboDragging) {
                    comboDragging = false;
                    persistComboPosition();
                }
                return true;

            default:
                return false;
        }
    }

    private FrameLayout.LayoutParams getComboLayoutParams() {
        if (comboContainer != null && comboContainer.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            return (FrameLayout.LayoutParams) comboContainer.getLayoutParams();
        }
        return null;
    }

    private void applyComboVisibilityAndPosition() {
        if (comboContainer == null) {
            return;
        }
        boolean shouldShow = prefConfig.showEdgeQuickMenu
                && expanded
                && prefConfig.edgeComboVisible
                && comboContainer.getChildCount() > 0;
        comboContainer.setVisibility(shouldShow ? View.VISIBLE : View.GONE);
        if (!shouldShow) {
            return;
        }
        int parentW = parentLayout.getWidth();
        int parentH = parentLayout.getHeight();
        FrameLayout.LayoutParams lp = getComboLayoutParams();
        if (lp == null || parentW <= 0 || parentH <= 0) {
            return;
        }
        int wSpec = View.MeasureSpec.makeMeasureSpec(parentW, View.MeasureSpec.AT_MOST);
        int hSpec = View.MeasureSpec.makeMeasureSpec(parentH, View.MeasureSpec.AT_MOST);
        comboContainer.measure(wSpec, hSpec);
        int comboW = comboContainer.getMeasuredWidth();
        int comboH = comboContainer.getMeasuredHeight();
        int maxLeft = Math.max(0, parentW - comboW);
        int maxTop = Math.max(0, parentH - comboH);

        int desiredLeft;
        int desiredTop;
        int marginPx = Math.round(10 * context.getResources().getDisplayMetrics().density);
        if (prefConfig.edgeComboXRatio >= 0f && prefConfig.edgeComboYRatio >= 0f) {
            desiredLeft = Math.round(maxLeft * Math.max(0f, Math.min(1f, prefConfig.edgeComboXRatio)));
            desiredTop = Math.round(maxTop * Math.max(0f, Math.min(1f, prefConfig.edgeComboYRatio)));
        } else if ("top".equals(prefConfig.edgeComboPosition)) {
            desiredLeft = Math.max(0, (parentW - comboW) / 2);
            desiredTop = Math.min(marginPx, maxTop);
        } else if ("right".equals(prefConfig.edgeComboPosition)) {
            int panelW = rootView.getWidth() > 0 ? rootView.getWidth() : Math.round(84 * context.getResources().getDisplayMetrics().density);
            desiredLeft = Math.max(0, Math.min(parentW - comboW - panelW - marginPx, maxLeft));
            desiredTop = Math.max(0, (parentH - comboH) / 2);
        } else {
            desiredLeft = Math.max(0, (parentW - comboW) / 2);
            desiredTop = Math.max(0, maxTop - marginPx);
        }

        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = Math.max(0, Math.min(desiredLeft, maxLeft));
        lp.topMargin = Math.max(0, Math.min(desiredTop, maxTop));
        comboContainer.setLayoutParams(lp);
    }

    private void moveComboContainerTo(int desiredLeft, int desiredTop) {
        if (comboContainer == null) {
            return;
        }
        int parentW = parentLayout.getWidth();
        int parentH = parentLayout.getHeight();
        FrameLayout.LayoutParams lp = getComboLayoutParams();
        if (lp == null || parentW <= 0 || parentH <= 0) {
            return;
        }
        int comboW = comboContainer.getWidth() > 0 ? comboContainer.getWidth() : comboContainer.getMeasuredWidth();
        int comboH = comboContainer.getHeight() > 0 ? comboContainer.getHeight() : comboContainer.getMeasuredHeight();
        int maxLeft = Math.max(0, parentW - comboW);
        int maxTop = Math.max(0, parentH - comboH);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = Math.max(0, Math.min(desiredLeft, maxLeft));
        lp.topMargin = Math.max(0, Math.min(desiredTop, maxTop));
        comboContainer.setLayoutParams(lp);
    }

    private void persistComboPosition() {
        if (comboContainer == null) {
            return;
        }
        int parentW = parentLayout.getWidth();
        int parentH = parentLayout.getHeight();
        FrameLayout.LayoutParams lp = getComboLayoutParams();
        if (lp == null || parentW <= 0 || parentH <= 0) {
            return;
        }
        int comboW = comboContainer.getWidth() > 0 ? comboContainer.getWidth() : comboContainer.getMeasuredWidth();
        int comboH = comboContainer.getHeight() > 0 ? comboContainer.getHeight() : comboContainer.getMeasuredHeight();
        float xRatio = Math.max(0f, Math.min(1f, (float) lp.leftMargin / (float) Math.max(1, parentW - comboW)));
        float yRatio = Math.max(0f, Math.min(1f, (float) lp.topMargin / (float) Math.max(1, parentH - comboH)));
        prefConfig.edgeComboXRatio = xRatio;
        prefConfig.edgeComboYRatio = yRatio;
        savePreference(editor -> {
            editor.putFloat(PreferenceConfiguration.FLOAT_EDGE_COMBO_X_RATIO, xRatio);
            editor.putFloat(PreferenceConfiguration.FLOAT_EDGE_COMBO_Y_RATIO, yRatio);
        });
    }

    private void showComboConfigDialog() {
        Set<String> current = parseEnabledCombos(prefConfig.edgeComboItems);
        CharSequence[] labels = new CharSequence[ALL_COMBO_PRESETS.length];
        boolean[] checked = new boolean[ALL_COMBO_PRESETS.length];
        for (int i = 0; i < ALL_COMBO_PRESETS.length; i++) {
            labels[i] = ALL_COMBO_PRESETS[i].label;
            checked[i] = current.contains(ALL_COMBO_PRESETS[i].key);
        }

        new AlertDialog.Builder(context)
                .setTitle(R.string.edge_combo_configure)
                .setMultiChoiceItems(labels, checked, (dialog, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton(R.string.edge_menu_save, (dialog, which) -> {
                    Set<String> updated = new LinkedHashSet<>();
                    for (int i = 0; i < ALL_COMBO_PRESETS.length; i++) {
                        if (checked[i]) {
                            updated.add(ALL_COMBO_PRESETS[i].key);
                        }
                    }
                    String serialized = serializeEnabledItems(updated);
                    prefConfig.edgeComboItems = serialized;
                    savePreference(editor -> editor.putString(
                            PreferenceConfiguration.STRING_EDGE_COMBO_ITEMS,
                            serialized
                    ));
                    rebuildComboButtons();
                    applyComboVisibilityAndPosition();
                })
                .setNeutralButton(R.string.edge_combo_position_title, (dialog, which) -> showComboPositionDialog())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showComboPositionDialog() {
        final String[] values = {"bottom", "top", "right"};
        final CharSequence[] labels = {
                context.getString(R.string.edge_combo_pos_bottom),
                context.getString(R.string.edge_combo_pos_top),
                context.getString(R.string.edge_combo_pos_right)
        };
        int selected = 0;
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(prefConfig.edgeComboPosition)) {
                selected = i;
                break;
            }
        }
        new AlertDialog.Builder(context)
                .setTitle(R.string.edge_combo_position_title)
                .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                    String pos = values[which];
                    prefConfig.edgeComboPosition = pos;
                    prefConfig.edgeComboXRatio = -1f;
                    prefConfig.edgeComboYRatio = -1f;
                    savePreference(editor -> {
                        editor.putString(PreferenceConfiguration.STRING_EDGE_COMBO_POSITION, pos);
                        editor.putFloat(PreferenceConfiguration.FLOAT_EDGE_COMBO_X_RATIO, -1f);
                        editor.putFloat(PreferenceConfiguration.FLOAT_EDGE_COMBO_Y_RATIO, -1f);
                    });
                    dialog.dismiss();
                    rebuildComboButtons();
                    applyComboVisibilityAndPosition();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    @NonNull
    static Set<String> parseEnabledCombos(String raw) {
        Set<String> result = new LinkedHashSet<>();
        if (raw == null) {
            result.addAll(Arrays.asList(PreferenceConfiguration.DEFAULT_EDGE_COMBO_ITEMS.split(",")));
            return result;
        }
        if (raw.trim().isEmpty()) {
            return result;
        }
        for (String token : raw.split(",")) {
            String trimmed = token.trim();
            if (!trimmed.isEmpty()) {
                result.add(trimmed);
            }
        }
        return result;
    }

    private void showCustomizeDialog() {
        Set<String> current = parseEnabledItems(prefConfig.edgeQuickMenuItems);
        CharSequence[] labels = new CharSequence[ALL_ITEM_KEYS.length];
        boolean[] checked = new boolean[ALL_ITEM_KEYS.length];
        for (int i = 0; i < ALL_ITEM_KEYS.length; i++) {
            labels[i] = context.getString(ALL_ITEM_LABELS[i]);
            checked[i] = current.contains(ALL_ITEM_KEYS[i]);
        }

        new AlertDialog.Builder(context)
                .setTitle(R.string.edge_menu_customize)
                .setMultiChoiceItems(labels, checked, (dialog, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton(R.string.edge_menu_save, (dialog, which) -> {
                    Set<String> updated = new LinkedHashSet<>();
                    for (int i = 0; i < ALL_ITEM_KEYS.length; i++) {
                        if (checked[i]) {
                            updated.add(ALL_ITEM_KEYS[i]);
                        }
                    }
                    String serialized = serializeEnabledItems(updated);
                    prefConfig.edgeQuickMenuItems = serialized;
                    savePreference(editor -> editor.putString(
                            PreferenceConfiguration.STRING_EDGE_QUICK_MENU_ITEMS,
                            serialized
                    ));
                    applyVisibilityAndItems();
                    refreshActiveStates();
                    applyCenteredOrClampedPosition();
                    handler.post(this::applyCenteredOrClampedPosition);
                })
                .setNeutralButton(R.string.edge_combo_configure, (dialog, which) -> showComboConfigDialog())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void setItemActive(ImageButton button, boolean active) {
        button.setBackgroundResource(active ? R.drawable.bg_edge_menu_item_active : R.drawable.bg_edge_menu_item);
    }

    private FrameLayout.LayoutParams getRootLayoutParams() {
        if (rootView.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            return (FrameLayout.LayoutParams) rootView.getLayoutParams();
        }
        return null;
    }

    private void applySavedVerticalPosition() {
        if (expanded) {
            applyCenteredOrClampedPosition();
            return;
        }
        int parentH = parentLayout.getHeight();
        int viewH = handleView.getHeight() > 0 ? handleView.getHeight() : rootView.getHeight();
        FrameLayout.LayoutParams lp = getRootLayoutParams();
        if (lp == null || parentH <= 0 || viewH <= 0) {
            return;
        }
        int maxTop = Math.max(0, parentH - viewH);
        int desiredTop = Math.round(maxTop * Math.max(0f, Math.min(1f, prefConfig.edgeQuickMenuYRatio)));
        lp.gravity = Gravity.TOP | getHorizontalGravity();
        lp.topMargin = Math.max(0, Math.min(desiredTop, maxTop));
        rootView.setLayoutParams(lp);
    }

    private void applyCenteredOrClampedPosition() {
        int parentH = parentLayout.getHeight();
        FrameLayout.LayoutParams lp = getRootLayoutParams();
        if (lp == null || parentH <= 0) {
            return;
        }
        int handleH = handleView.getHeight() > 0
                ? handleView.getHeight()
                : Math.round(52 * context.getResources().getDisplayMetrics().density);
        int rootH = measureExpandedRootHeight();
        int clampedHandleTop = Math.round(Math.max(0, parentH - handleH) * Math.max(0f, Math.min(1f, prefConfig.edgeQuickMenuYRatio)));
        int desiredCenterY = clampedHandleTop + (handleH / 2);
        int maxRootTop = Math.max(0, parentH - rootH);
        int desiredRootTop = Math.max(0, Math.min(desiredCenterY - (rootH / 2), maxRootTop));

        lp.gravity = Gravity.TOP | getHorizontalGravity();
        lp.topMargin = desiredRootTop;
        rootView.setLayoutParams(lp);
    }

    private int measureExpandedRootHeight() {
        int parentW = parentLayout.getWidth() > 0
                ? parentLayout.getWidth()
                : context.getResources().getDisplayMetrics().widthPixels;
        int wSpec = View.MeasureSpec.makeMeasureSpec(parentW, View.MeasureSpec.AT_MOST);
        int hSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        rootView.measure(wSpec, hSpec);
        return Math.max(rootView.getMeasuredHeight(), handleView.getHeight());
    }

    private void moveVerticallyTo(int desiredTop) {
        int parentH = parentLayout.getHeight();
        int viewH = rootView.getHeight();
        FrameLayout.LayoutParams lp = getRootLayoutParams();
        if (lp == null || parentH <= 0 || viewH <= 0) {
            return;
        }
        int maxTop = Math.max(0, parentH - viewH);
        int clampedTop = Math.max(0, Math.min(desiredTop, maxTop));
        int desiredGravity = Gravity.TOP | getHorizontalGravity();
        if (lp.gravity != desiredGravity || lp.topMargin != clampedTop) {
            lp.gravity = desiredGravity;
            lp.topMargin = clampedTop;
            rootView.setLayoutParams(lp);
        }
    }

    private void persistVerticalPosition() {
        int parentH = parentLayout.getHeight();
        int viewH = rootView.getHeight();
        FrameLayout.LayoutParams lp = getRootLayoutParams();
        if (lp == null || parentH <= 0 || viewH <= 0) {
            return;
        }
        int maxTop = Math.max(1, parentH - viewH);
        float ratio = Math.max(0f, Math.min(1f, (float) lp.topMargin / (float) maxTop));
        prefConfig.edgeQuickMenuYRatio = ratio;
        savePreference(editor -> editor.putFloat(
                PreferenceConfiguration.FLOAT_EDGE_QUICK_MENU_Y_RATIO,
                ratio
        ));
    }

    private interface PrefEdit {
        void apply(SharedPreferences.Editor editor);
    }

    private void savePreference(PrefEdit edit) {
        SharedPreferences prefs = ProfilesManager.getInstance().getOverlayingSharedPreferences(context);
        SharedPreferences.Editor editor = prefs.edit();
        edit.apply(editor);
        editor.apply();
    }

    @NonNull
    static Set<String> parseEnabledItems(String raw) {
        Set<String> result = new LinkedHashSet<>();
        if (raw == null) {
            result.addAll(Arrays.asList(PreferenceConfiguration.DEFAULT_EDGE_QUICK_MENU_ITEMS.split(",")));
            return result;
        }
        if (raw.trim().isEmpty()) {
            return result;
        }
        for (String token : raw.split(",")) {
            String trimmed = token.trim();
            if (!trimmed.isEmpty()) {
                result.add(trimmed);
            }
        }
        return result;
    }

    @NonNull
    static String serializeEnabledItems(@NonNull Set<String> items) {
        StringBuilder sb = new StringBuilder();
        for (String item : items) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(item);
        }
        return sb.toString();
    }
}
