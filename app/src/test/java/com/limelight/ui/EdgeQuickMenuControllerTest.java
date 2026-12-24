package com.limelight.ui;

import android.content.Context;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.R;
import com.limelight.binding.input.KeyboardTranslator;
import com.limelight.preferences.PreferenceConfiguration;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33})
public class EdgeQuickMenuControllerTest {
    private Context ctx;
    private PreferenceConfiguration prefConfig;
    private FrameLayout parent;
    private AtomicInteger mouseMode;
    private AtomicReference<short[]> lastCombo;

    @Before
    public void setUp() {
        ctx = ApplicationProvider.getApplicationContext();
        prefConfig = new PreferenceConfiguration();
        prefConfig.showEdgeQuickMenu = true;
        prefConfig.edgeQuickMenuLocked = true;
        prefConfig.edgeQuickMenuYRatio = 0.5f;
        prefConfig.edgeQuickMenuItems = PreferenceConfiguration.DEFAULT_EDGE_QUICK_MENU_ITEMS;
        prefConfig.edgeComboItems = PreferenceConfiguration.DEFAULT_EDGE_COMBO_ITEMS;
        prefConfig.edgeComboVisible = true;
        prefConfig.edgeComboPosition = "bottom";
        prefConfig.edgeComboXRatio = -1f;
        prefConfig.edgeComboYRatio = -1f;
        prefConfig.geminiApiKey = "";
        mouseMode = new AtomicInteger(0);
        lastCombo = new AtomicReference<>(null);

        parent = new FrameLayout(ctx);
        LayoutInflater.from(ctx).inflate(R.layout.layout_edge_quick_menu, parent, true);
        LayoutInflater.from(ctx).inflate(R.layout.layout_edge_combos, parent, true);
        layoutContainer(parent, 1920, 1080);
    }

    private static void layoutContainer(FrameLayout container, int width, int height) {
        int wSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        int hSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        container.measure(wSpec, hSpec);
        container.layout(0, 0, width, height);
    }

    private EdgeQuickMenuController createController() {
        return new EdgeQuickMenuController(ctx, parent, prefConfig, new EdgeQuickMenuController.Callbacks() {
            @Override
            public void onSelectMouseMode(int mode) {
                mouseMode.set(mode);
            }

            @Override
            public int getCurrentMouseMode() {
                return mouseMode.get();
            }

            @Override
            public void onToggleNativeKeyboard() {}

            @Override
            public void onToggleVoiceBar() {}

            @Override
            public void onSendEnterOrInject() {}

            @Override
            public void onToggleZoomMode() {}

            @Override
            public boolean isZoomModeEnabled() {
                return false;
            }

            @Override
            public void onToggleHud() {}

            @Override
            public boolean isHudEnabled() {
                return false;
            }

            @Override
            public void onSendKeyCombo(short[] keys) {
                lastCombo.set(keys);
            }
        });
    }

    @Test
    public void parseAndSerializeItems_handlesDefaultsAndCustomSets() {
        Set<String> defaults = EdgeQuickMenuController.parseEnabledItems(null);
        assertTrue(defaults.contains(EdgeQuickMenuController.ITEM_MULTI_TOUCH));
        assertTrue(defaults.contains(EdgeQuickMenuController.ITEM_ABSOLUTE_TOUCH));
        assertTrue(defaults.contains(EdgeQuickMenuController.ITEM_VOICE_BAR));

        String serialized = EdgeQuickMenuController.serializeEnabledItems(
                EdgeQuickMenuController.parseEnabledItems("absolute_touch, keyboard, enter")
        );
        assertEquals("absolute_touch,keyboard,enter", serialized);
    }

    @Test
    public void voiceBarShortcut_hiddenWithoutApiKey_andVisibleWithApiKey() {
        View voiceBtn = parent.findViewById(R.id.edgeBtnVoiceBar);
        EdgeQuickMenuController controller = createController();
        assertEquals(View.GONE, voiceBtn.getVisibility());

        prefConfig.geminiApiKey = "AIzaTestKey123";
        controller.applyVisibilityAndItems();
        assertEquals(View.VISIBLE, voiceBtn.getVisibility());
    }

    @Test
    public void tappingHandle_expandsPanel_andMouseModeButtonsSwitchMode() {
        EdgeQuickMenuController controller = createController();
        View panel = parent.findViewById(R.id.edgeQuickMenuPanel);
        View handle = parent.findViewById(R.id.edgeQuickMenuHandle);
        View absBtn = parent.findViewById(R.id.edgeBtnAbsoluteTouch);

        assertFalse(controller.isExpanded());
        assertEquals(View.GONE, panel.getVisibility());

        long t = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 10f, 10f, 0);
        MotionEvent up = MotionEvent.obtain(t, t + 10, MotionEvent.ACTION_UP, 10f, 10f, 0);
        handle.dispatchTouchEvent(down);
        handle.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();

        assertTrue(controller.isExpanded());
        assertEquals(View.VISIBLE, panel.getVisibility());

        absBtn.performClick();
        assertEquals(1, mouseMode.get());
        assertFalse(controller.isExpanded());
        assertEquals(View.GONE, panel.getVisibility());
        assertEquals(ctx.getString(R.string.edge_menu_absolute_touch), ShadowToast.getTextOfLatestToast());
    }

    @Test
    public void handleLongPressDrag_movesOnlyWhenUnlocked() {
        EdgeQuickMenuController controller = createController();
        View root = parent.findViewById(R.id.edgeQuickMenuRoot);
        View handle = parent.findViewById(R.id.edgeQuickMenuHandle);
        layoutContainer(parent, 1920, 1080);
        ShadowLooper.idleMainLooper();
        layoutContainer(parent, 1920, 1080);

        FrameLayout.LayoutParams lpLocked = (FrameLayout.LayoutParams) root.getLayoutParams();
        int initialTop = lpLocked.topMargin;
        assertTrue(initialTop > 400);

        // Locked: long press drag must not move handle
        long t0 = SystemClock.uptimeMillis();
        MotionEvent d0 = MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, 1900f, 540f, 0);
        handle.dispatchTouchEvent(d0);
        ShadowLooper.idleMainLooper(350, TimeUnit.MILLISECONDS);
        MotionEvent m0 = MotionEvent.obtain(t0, t0 + 360, MotionEvent.ACTION_MOVE, 1900f, 200f, 0);
        MotionEvent u0 = MotionEvent.obtain(t0, t0 + 380, MotionEvent.ACTION_UP, 1900f, 200f, 0);
        handle.dispatchTouchEvent(m0);
        handle.dispatchTouchEvent(u0);
        d0.recycle();
        m0.recycle();
        u0.recycle();
        assertEquals(0.5f, prefConfig.edgeQuickMenuYRatio, 0.01f);
        // Close panel if tap expanded it, and verify topMargin returned to initialTop
        if (controller.isExpanded()) {
            controller.collapse();
        }
        ShadowLooper.idleMainLooper();
        assertEquals(initialTop, ((FrameLayout.LayoutParams) root.getLayoutParams()).topMargin);

        // Unlock: long press drag moves handle vertically
        parent.findViewById(R.id.edgeBtnLock).performClick();
        assertFalse(prefConfig.edgeQuickMenuLocked);

        long t1 = t0 + 500;
        MotionEvent d1 = MotionEvent.obtain(t1, t1, MotionEvent.ACTION_DOWN, 1900f, 540f, 0);
        handle.dispatchTouchEvent(d1);
        ShadowLooper.idleMainLooper(350, TimeUnit.MILLISECONDS);
        MotionEvent m1 = MotionEvent.obtain(t1, t1 + 360, MotionEvent.ACTION_MOVE, 1900f, 180f, 0);
        MotionEvent u1 = MotionEvent.obtain(t1, t1 + 380, MotionEvent.ACTION_UP, 1900f, 180f, 0);
        handle.dispatchTouchEvent(m1);
        handle.dispatchTouchEvent(u1);
        d1.recycle();
        m1.recycle();
        u1.recycle();

        int movedTop = ((FrameLayout.LayoutParams) root.getLayoutParams()).topMargin;
        assertTrue(movedTop < initialTop - 100);
        assertTrue(movedTop >= 0);
    }

    @Test
    public void sideAndOpacitySettings_anchorLeftAndAdjustHandleAlpha() {
        prefConfig.edgeQuickMenuSide = "left";
        prefConfig.edgeQuickMenuOpacity = 45;

        EdgeQuickMenuController controller = createController();
        LinearLayout root = parent.findViewById(R.id.edgeQuickMenuRoot);
        View handle = parent.findViewById(R.id.edgeQuickMenuHandle);

        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) root.getLayoutParams();
        assertEquals(Gravity.TOP | Gravity.START, lp.gravity);
        assertEquals(R.id.edgeQuickMenuHandle, root.getChildAt(0).getId());
        assertEquals(R.id.edgeQuickMenuPanel, root.getChildAt(1).getId());
        assertEquals(0.45f, handle.getAlpha(), 0.01f);

        prefConfig.edgeQuickMenuSide = "right";
        prefConfig.edgeQuickMenuOpacity = 80;
        controller.applyVisibilityAndItems();

        FrameLayout.LayoutParams lpRight = (FrameLayout.LayoutParams) root.getLayoutParams();
        assertEquals(Gravity.TOP | Gravity.END, lpRight.gravity);
        assertEquals(R.id.edgeQuickMenuPanel, root.getChildAt(0).getId());
        assertEquals(R.id.edgeQuickMenuHandle, root.getChildAt(1).getId());
        assertEquals(0.80f, handle.getAlpha(), 0.01f);
    }

    @Test
    public void expandingManyShortcuts_wrapsIntoMultipleColumns_andKeepsHandleCenteredOnScreen() {
        prefConfig.edgeQuickMenuItems =
                "multi_touch,absolute_touch,trackpad_natural,trackpad_gaming,keyboard,voice_bar,enter,zoom,hud";
        prefConfig.geminiApiKey = "AIzaTestKey123";
        prefConfig.edgeQuickMenuYRatio = 0.5f;

        EdgeQuickMenuController controller = createController();
        View root = parent.findViewById(R.id.edgeQuickMenuRoot);
        View handle = parent.findViewById(R.id.edgeQuickMenuHandle);
        layoutContainer(parent, 1920, 1080);
        ShadowLooper.idleMainLooper();
        layoutContainer(parent, 1920, 1080);

        int collapsedCenterY = ((FrameLayout.LayoutParams) root.getLayoutParams()).topMargin + (handle.getHeight() / 2);

        controller.toggleExpanded();
        ShadowLooper.idleMainLooper();
        layoutContainer(parent, 1920, 1080);

        assertTrue(controller.getColumnCount() >= 2);
        FrameLayout.LayoutParams expandedLp = (FrameLayout.LayoutParams) root.getLayoutParams();
        assertTrue(expandedLp.topMargin >= 0);
        assertTrue(expandedLp.topMargin + root.getHeight() <= parent.getHeight());

        int expandedCenterY = expandedLp.topMargin + (root.getHeight() / 2);
        assertTrue(Math.abs(expandedCenterY - collapsedCenterY) <= 4);
    }

    @Test
    public void floatingCombos_toggleWithX_sendAndCollapseOnTap_andSupportPositions() {
        EdgeQuickMenuController controller = createController();
        LinearLayout comboContainer = parent.findViewById(R.id.edgeComboContainer);
        View toggleCombosBtn = parent.findViewById(R.id.edgeBtnToggleCombos);

        // Collapsed -> floating combos hidden
        assertEquals(View.GONE, comboContainer.getVisibility());

        // Expand -> floating combos visible with transparent background (no bar)
        controller.toggleExpanded();
        ShadowLooper.idleMainLooper();
        assertEquals(View.VISIBLE, comboContainer.getVisibility());
        assertEquals(null, comboContainer.getBackground());
        assertEquals(LinearLayout.HORIZONTAL, comboContainer.getOrientation());

        // Tap X toggle -> combos hidden immediately while menu stays expanded
        toggleCombosBtn.performClick();
        assertFalse(prefConfig.edgeComboVisible);
        assertEquals(View.GONE, comboContainer.getVisibility());
        assertTrue(controller.isExpanded());

        // Tap X toggle again -> combos reappear
        toggleCombosBtn.performClick();
        assertTrue(prefConfig.edgeComboVisible);
        assertEquals(View.VISIBLE, comboContainer.getVisibility());

        // Tap Alt + Enter pill -> sends VK_LMENU + VK_RETURN, shows toast, collapses both
        View altEnterPill = comboContainer.findViewWithTag("alt_enter");
        long t = SystemClock.uptimeMillis();
        MotionEvent d = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 10f, 10f, 0);
        MotionEvent u = MotionEvent.obtain(t, t + 10, MotionEvent.ACTION_UP, 10f, 10f, 0);
        altEnterPill.dispatchTouchEvent(d);
        altEnterPill.dispatchTouchEvent(u);
        d.recycle();
        u.recycle();

        short[] sent = lastCombo.get();
        assertEquals(2, sent.length);
        assertEquals((short) KeyboardTranslator.VK_LMENU, sent[0]);
        assertEquals((short) KeyboardTranslator.VK_RETURN, sent[1]);
        assertEquals("Alt + Enter", ShadowToast.getTextOfLatestToast());
        assertFalse(controller.isExpanded());
        assertEquals(View.GONE, comboContainer.getVisibility());

        // Right-side style -> vertical orientation
        prefConfig.edgeComboPosition = "right";
        controller.toggleExpanded();
        ShadowLooper.idleMainLooper();
        assertEquals(LinearLayout.VERTICAL, comboContainer.getOrientation());
    }
}
