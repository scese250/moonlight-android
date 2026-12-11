package com.limelight.binding.input.virtual_controller.keyboard;

import android.content.Context;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.R;
import com.limelight.preferences.PreferenceConfiguration;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33})
public class KeyBoardLayoutControllerDragTest {
    private Context ctx;
    private PreferenceConfiguration prefConfig;

    @Before
    public void setUp() {
        ctx = ApplicationProvider.getApplicationContext();
        prefConfig = new PreferenceConfiguration();
        prefConfig.onscreenKeyboardAutoFitDisabled = true;
        prefConfig.onscreenKeyboardHeight = 400;
        prefConfig.onscreenKeyboardWidth = 600;
        prefConfig.onscreenKeyboardAlignMode = "center";
        prefConfig.oscKeyboardOpacity = 90;
    }

    private static void layoutContainer(FrameLayout container, int width, int height) {
        int wSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        int hSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        container.measure(wSpec, hSpec);
        container.layout(0, 0, width, height);
    }

    @Test
    public void draggingUpward_movesActualTopBoundsAboveHalfScreenWithoutTranslationY() {
        FrameLayout container = new FrameLayout(ctx);
        layoutContainer(container, 1920, 1080);

        KeyBoardLayoutController controller = new KeyBoardLayoutController(container, ctx, prefConfig);
        controller.refreshLayout();
        controller.show();
        layoutContainer(container, 1920, 1080);

        View keyboardView = container.getChildAt(0);
        assertNotNull(keyboardView);
        View dragHandle = keyboardView.findViewById(R.id.axKeyboardDragHandle);
        assertNotNull(dragHandle);

        int initialTop = keyboardView.getTop();
        int initialLeft = keyboardView.getLeft();
        assertTrue(initialTop >= 540);
        assertEquals(0f, keyboardView.getTranslationY(), 0.01f);

        long downTime = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 900f, 700f, 0);
        MotionEvent moveUp = MotionEvent.obtain(downTime, downTime + 16, MotionEvent.ACTION_MOVE, 650f, 200f, 0);
        MotionEvent up = MotionEvent.obtain(downTime, downTime + 32, MotionEvent.ACTION_UP, 650f, 200f, 0);

        dragHandle.dispatchTouchEvent(down);
        dragHandle.dispatchTouchEvent(moveUp);
        dragHandle.dispatchTouchEvent(up);
        layoutContainer(container, 1920, 1080);

        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) keyboardView.getLayoutParams();
        assertEquals(Gravity.TOP | Gravity.START, lp.gravity);
        assertEquals(0f, keyboardView.getTranslationY(), 0.01f);
        assertEquals(0f, keyboardView.getTranslationX(), 0.01f);
        assertTrue(keyboardView.getTop() < initialTop - 400);
        assertTrue(keyboardView.getTop() >= 0);
        assertTrue(keyboardView.getLeft() < initialLeft);

        down.recycle();
        moveUp.recycle();
        up.recycle();
    }

    @Test
    public void draggingPastTopEdge_clampsToZero_andDoubleTapResetsToBottom() {
        FrameLayout container = new FrameLayout(ctx);
        layoutContainer(container, 1920, 1080);

        KeyBoardLayoutController controller = new KeyBoardLayoutController(container, ctx, prefConfig);
        controller.refreshLayout();
        controller.show();
        layoutContainer(container, 1920, 1080);

        View keyboardView = container.getChildAt(0);
        View dragHandle = keyboardView.findViewById(R.id.axKeyboardDragHandle);
        int defaultTop = keyboardView.getTop();
        int defaultLeft = keyboardView.getLeft();

        long t0 = SystemClock.uptimeMillis();
        MotionEvent down1 = MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, 900f, 900f, 0);
        MotionEvent moveWayUp = MotionEvent.obtain(t0, t0 + 16, MotionEvent.ACTION_MOVE, 900f, -500f, 0);
        MotionEvent up1 = MotionEvent.obtain(t0, t0 + 32, MotionEvent.ACTION_UP, 900f, -500f, 0);

        dragHandle.dispatchTouchEvent(down1);
        dragHandle.dispatchTouchEvent(moveWayUp);
        dragHandle.dispatchTouchEvent(up1);
        layoutContainer(container, 1920, 1080);

        assertEquals(0, keyboardView.getTop());

        long t1 = t0 + 80;
        MotionEvent down2 = MotionEvent.obtain(t1, t1, MotionEvent.ACTION_DOWN, 900f, 50f, 0);
        MotionEvent up2 = MotionEvent.obtain(t1, t1 + 10, MotionEvent.ACTION_UP, 900f, 50f, 0);
        dragHandle.dispatchTouchEvent(down2);
        dragHandle.dispatchTouchEvent(up2);
        layoutContainer(container, 1920, 1080);

        assertEquals(defaultTop, keyboardView.getTop());
        assertEquals(defaultLeft, keyboardView.getLeft());

        down1.recycle();
        moveWayUp.recycle();
        up1.recycle();
        down2.recycle();
        up2.recycle();
    }
}
