package com.limelight.ui;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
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
import android.widget.Toast;

import androidx.annotation.NonNull;

import com.limelight.R;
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
    private Toast activeToast;

    private boolean expanded = false;
    private boolean dragging = false;
    private boolean longPressArmed = false;
    private float dragStartRawX;
    private float dragStartRawY;
    private int dragStartTopMargin;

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

        initListeners();
        applyVisibilityAndItems();
        refreshActiveStates();
        parentLayout.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if ((b - t) != (ob - ot)) {
                applySavedVerticalPosition();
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
    }

    private void showSelectionToast(int labelResId) {
        if (activeToast != null) {
            activeToast.cancel();
        }
        activeToast = Toast.makeText(context, labelResId, Toast.LENGTH_SHORT);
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
            handler.post(this::applyCenteredOrClampedPosition);
        }
    }

    public void collapse() {
        expanded = false;
        panelView.setVisibility(View.GONE);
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
    }

    private void rebuildPanelColumns() {
        List<ImageButton> visibleItems = new ArrayList<>();
        ImageButton[] ordered = {
                btnMultiTouch,
                btnAbsoluteTouch,
                btnTrackpadNatural,
                btnTrackpadGaming,
                btnKeyboard,
                btnVoiceBar,
                btnEnter,
                btnZoom,
                btnHud,
                btnLock,
                btnCustomize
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
