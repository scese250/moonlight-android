package com.limelight.binding.input.virtual_controller.keyboard;

import android.content.Context;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.R;
import com.limelight.preferences.PreferenceConfiguration;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33})
public class KeyBoardLayoutControllerTranscribeTest {
    private Context ctx;
    private PreferenceConfiguration prefConfig;

    @Before
    public void setUp() {
        ctx = ApplicationProvider.getApplicationContext();
        prefConfig = new PreferenceConfiguration();
        prefConfig.onscreenKeyboardAutoFitDisabled = true;
        prefConfig.onscreenKeyboardHeight = 400;
        prefConfig.onscreenKeyboardWidth = 800;
        prefConfig.onscreenKeyboardAlignMode = "center";
        prefConfig.oscKeyboardOpacity = 90;
    }

    private static void layoutContainer(FrameLayout container, int width, int height) {
        int wSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        int hSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        container.measure(wSpec, hSpec);
        container.layout(0, 0, width, height);
    }

    private static void tapView(View target) {
        long t = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 10f, 10f, 0);
        MotionEvent up = MotionEvent.obtain(t, t + 10, MotionEvent.ACTION_UP, 10f, 10f, 0);
        target.dispatchTouchEvent(down);
        target.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();
    }

    @Test
    public void transcribeButton_isHiddenWithoutApiKey_andVisibleWithApiKey() {
        FrameLayout container = new FrameLayout(ctx);
        prefConfig.geminiApiKey = "";
        KeyBoardLayoutController controller = new KeyBoardLayoutController(container, ctx, prefConfig);
        controller.refreshLayout();

        View keyboardView = container.getChildAt(0);
        View transcribeBtn = keyboardView.findViewById(R.id.axKeyboardBtnTranscribe);
        assertEquals(View.GONE, transcribeBtn.getVisibility());

        prefConfig.geminiApiKey = "AIzaTestKey123";
        controller.refreshLayout();
        assertEquals(View.VISIBLE, transcribeBtn.getVisibility());
    }

    @Test
    public void collapseButton_hidesAndRestoresKeyboardKeys() {
        FrameLayout container = new FrameLayout(ctx);
        layoutContainer(container, 1920, 1080);

        KeyBoardLayoutController controller = new KeyBoardLayoutController(container, ctx, prefConfig);
        controller.refreshLayout();
        controller.show();
        layoutContainer(container, 1920, 1080);

        View keyboardView = container.getChildAt(0);
        View keysContainer = keyboardView.findViewById(R.id.axKeyboardKeysContainer);
        TextView collapseBtn = keyboardView.findViewById(R.id.axKeyboardBtnCollapse);
        int expandedHeight = keyboardView.getHeight();
        assertEquals(View.VISIBLE, keysContainer.getVisibility());

        tapView(collapseBtn);
        layoutContainer(container, 1920, 1080);

        assertEquals(View.GONE, keysContainer.getVisibility());
        assertTrue(keyboardView.getHeight() < expandedHeight);

        tapView(collapseBtn);
        layoutContainer(container, 1920, 1080);

        assertEquals(View.VISIBLE, keysContainer.getVisibility());
        assertEquals(expandedHeight, keyboardView.getHeight());
    }

    @Test
    public void backspaceEditsPartialPreview_andEnterOrInjectButtonSendsUtf8() {
        FrameLayout container = new FrameLayout(ctx);
        prefConfig.geminiApiKey = "AIzaTestKey123";
        KeyBoardLayoutController controller = new KeyBoardLayoutController(container, ctx, prefConfig);
        controller.refreshLayout();
        controller.show();

        List<String> sentTexts = new ArrayList<>();
        controller.setTextSenderForTest(sentTexts::add);

        View keyboardView = container.getChildAt(0);
        View backKey = keyboardView.findViewWithTag(String.valueOf(KeyEvent.KEYCODE_DEL));
        View enterKey = keyboardView.findViewWithTag(String.valueOf(KeyEvent.KEYCODE_ENTER));
        View injectBtn = keyboardView.findViewById(R.id.axKeyboardBtnTranscribeInject);
        assertNotNull(backKey);
        assertNotNull(enterKey);
        assertNotNull(injectBtn);

        controller.getTranscribeBufferForTest().onInterim("Holaa");
        tapView(backKey);
        assertEquals("Hola", controller.getTranscribeBufferForTest().getPreviewText());

        tapView(enterKey);
        assertEquals(1, sentTexts.size());
        assertEquals("Hola", sentTexts.get(0));
        assertEquals("", controller.getTranscribeBufferForTest().getPreviewText());

        controller.getTranscribeBufferForTest().onFinal("Adiós");
        tapView(injectBtn);
        assertEquals(2, sentTexts.size());
        assertEquals("Adiós", sentTexts.get(1));
        assertEquals("", controller.getTranscribeBufferForTest().getPreviewText());
    }

    @Test
    public void holdingBackspace_continuouslyDeletesPreviewCharacters() {
        FrameLayout container = new FrameLayout(ctx);
        prefConfig.geminiApiKey = "AIzaTestKey123";
        KeyBoardLayoutController controller = new KeyBoardLayoutController(container, ctx, prefConfig);
        controller.refreshLayout();
        controller.show();

        View keyboardView = container.getChildAt(0);
        View backKey = keyboardView.findViewWithTag(String.valueOf(KeyEvent.KEYCODE_DEL));
        View previewBackBtn = keyboardView.findViewById(R.id.axKeyboardBtnTranscribeBackspace);
        assertNotNull(backKey);
        assertNotNull(previewBackBtn);

        controller.getTranscribeBufferForTest().onFinal("Palabra");
        long t0 = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, 10f, 10f, 0);
        backKey.dispatchTouchEvent(down);
        assertEquals("Palabr", controller.getTranscribeBufferForTest().getPreviewText());

        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        assertTrue(controller.getTranscribeBufferForTest().getPreviewText().length() <= 4);

        MotionEvent up = MotionEvent.obtain(t0, t0 + 500, MotionEvent.ACTION_UP, 10f, 10f, 0);
        backKey.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();

        int remainingAfterRelease = controller.getTranscribeBufferForTest().getPreviewText().length();
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);
        assertEquals(remainingAfterRelease, controller.getTranscribeBufferForTest().getPreviewText().length());

        // Also verify holding the dedicated preview backspace button repeats continuously
        controller.getTranscribeBufferForTest().clear();
        controller.getTranscribeBufferForTest().onFinal("HolaMundo");
        long t1 = SystemClock.uptimeMillis();
        MotionEvent downBar = MotionEvent.obtain(t1, t1, MotionEvent.ACTION_DOWN, 10f, 10f, 0);
        previewBackBtn.dispatchTouchEvent(downBar);
        assertEquals("HolaMund", controller.getTranscribeBufferForTest().getPreviewText());

        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        assertTrue(controller.getTranscribeBufferForTest().getPreviewText().length() <= 6);

        MotionEvent upBar = MotionEvent.obtain(t1, t1 + 500, MotionEvent.ACTION_UP, 10f, 10f, 0);
        previewBackBtn.dispatchTouchEvent(upBar);
        downBar.recycle();
        upBar.recycle();
    }

    @Test
    public void doubleInject_sendsEnterOnSecondTap_andSpanishKeysExist() {
        FrameLayout container = new FrameLayout(ctx);
        prefConfig.geminiApiKey = "AIzaTestKey123";
        List<String> sentTexts = new ArrayList<>();
        List<KeyEvent> sentKeys = new ArrayList<>();

        KeyBoardLayoutController controller = new KeyBoardLayoutController(container, ctx, prefConfig) {
            @Override
            public void sendKeyEvent(KeyEvent keyEvent) {
                sentKeys.add(keyEvent);
            }
        };
        controller.setTextSenderForTest(sentTexts::add);
        controller.refreshLayout();
        controller.show();

        View keyboardView = container.getChildAt(0);
        assertNotNull(keyboardView.findViewWithTag("utf8:ñ"));
        assertNotNull(keyboardView.findViewWithTag("pair:¡|¿"));
        assertNotNull(keyboardView.findViewWithTag("pair:ç|Ç"));
        assertNotNull(keyboardView.findViewWithTag("pair:,|;"));

        View injectBtn = keyboardView.findViewById(R.id.axKeyboardBtnTranscribeInject);
        controller.getTranscribeBufferForTest().onFinal("Hola");

        tapView(injectBtn);
        assertEquals(1, sentTexts.size());
        assertEquals("Hola", sentTexts.get(0));
        assertEquals(0, sentKeys.size());

        tapView(injectBtn);
        assertEquals(2, sentKeys.size());
        assertEquals(KeyEvent.KEYCODE_ENTER, sentKeys.get(0).getKeyCode());
        assertEquals(KeyEvent.ACTION_DOWN, sentKeys.get(0).getAction());
        assertEquals(KeyEvent.KEYCODE_ENTER, sentKeys.get(1).getKeyCode());
        assertEquals(KeyEvent.ACTION_UP, sentKeys.get(1).getAction());
    }

    @Test
    public void digitKeyLabels_updateForShiftAndCtrlAlt() {
        FrameLayout container = new FrameLayout(ctx);
        prefConfig.stickyModifierKey = true;
        KeyBoardLayoutController controller = new KeyBoardLayoutController(container, ctx, prefConfig);
        controller.refreshLayout();
        controller.show();

        View keyboardView = container.getChildAt(0);
        View shiftKey = keyboardView.findViewWithTag(String.valueOf(KeyEvent.KEYCODE_SHIFT_LEFT));
        View ctrlKey = keyboardView.findViewWithTag(String.valueOf(KeyEvent.KEYCODE_CTRL_LEFT));
        View altKey = keyboardView.findViewWithTag(String.valueOf(KeyEvent.KEYCODE_ALT_LEFT));
        TextView key1 = keyboardView.findViewWithTag(String.valueOf(KeyEvent.KEYCODE_1));
        TextView key2 = keyboardView.findViewWithTag(String.valueOf(KeyEvent.KEYCODE_2));
        TextView key5 = keyboardView.findViewWithTag(String.valueOf(KeyEvent.KEYCODE_5));
        TextView key0 = keyboardView.findViewWithTag(String.valueOf(KeyEvent.KEYCODE_0));

        assertEquals("1", key1.getText().toString());
        assertEquals("2", key2.getText().toString());
        assertEquals("5", key5.getText().toString());
        assertEquals("0", key0.getText().toString());

        // Shift active -> Spanish shifted symbols
        tapView(shiftKey);
        assertEquals("!", key1.getText().toString());
        assertEquals("\"", key2.getText().toString());
        assertEquals("%", key5.getText().toString());
        assertEquals("=", key0.getText().toString());

        // Pressing a non-modifier key releases one-shot Shift and restores digits
        tapView(key1);
        assertEquals("1", key1.getText().toString());
        assertEquals("2", key2.getText().toString());

        // Ctrl + Alt active -> Spanish AltGr symbols
        tapView(ctrlKey);
        tapView(altKey);
        assertEquals("|", key1.getText().toString());
        assertEquals("@", key2.getText().toString());
        assertEquals("€", key5.getText().toString());
        assertEquals("0", key0.getText().toString());
    }
}
