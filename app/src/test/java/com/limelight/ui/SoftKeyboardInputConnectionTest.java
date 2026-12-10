package com.limelight.ui;

import android.content.Context;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mockito;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33})
public class SoftKeyboardInputConnectionTest {
    private Context ctx;

    @Before
    public void setUp() {
        ctx = ApplicationProvider.getApplicationContext();
    }

    @Test
    public void composingText_flushesOnFinishComposingText() {
        StreamView view = new StreamView(ctx);
        StreamView.InputCallbacks cb = Mockito.mock(StreamView.InputCallbacks.class);
        view.setInputCallbacks(cb);
        view.setCommitTextEnabled(true);

        EditorInfo ei = new EditorInfo();
        InputConnection ic = view.onCreateInputConnection(ei);
        assertNotNull(ic);

        ic.setComposingText("español", 1);
        ic.finishComposingText();

        verify(cb, times(1)).handleCommitText("español");
        assertEquals("español", ic.getTextBeforeCursor(20, 0).toString());
    }

    @Test
    public void performEditorAction_sendTriggersEnterKey() {
        StreamView view = new StreamView(ctx);
        StreamView.InputCallbacks cb = Mockito.mock(StreamView.InputCallbacks.class);
        view.setInputCallbacks(cb);
        view.setCommitTextEnabled(true);

        EditorInfo ei = new EditorInfo();
        InputConnection ic = view.onCreateInputConnection(ei);
        assertNotNull(ic);

        ic.performEditorAction(EditorInfo.IME_ACTION_SEND);

        verify(cb, times(1)).handleKeyDown(Mockito.argThat(ev -> ev.getKeyCode() == KeyEvent.KEYCODE_ENTER));
        verify(cb, times(1)).handleKeyUp(Mockito.argThat(ev -> ev.getKeyCode() == KeyEvent.KEYCODE_ENTER));
    }

    @Test
    public void streamView_neverConsumesTouchEvents_whenCommitTextEnabled() {
        StreamView view = new StreamView(ctx);
        view.setCommitTextEnabled(true);
        MotionEvent down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 10f, 10f, 0);
        try {
            org.junit.Assert.assertFalse(view.onTouchEvent(down));
        } finally {
            down.recycle();
        }
    }
}
