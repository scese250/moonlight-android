package com.limelight.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;

import androidx.appcompat.widget.AppCompatEditText;

/**
 * EditText subclass that intercepts backspace events when the input box is empty
 * so soft keyboards can still delete characters on the remote host.
 */
public class StreamInputEditText extends AppCompatEditText {

    public interface OnEmptyBackspaceListener {
        void onEmptyBackspace(int count);
    }

    private OnEmptyBackspaceListener emptyBackspaceListener;

    public StreamInputEditText(Context context) {
        super(context);
    }

    public StreamInputEditText(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public StreamInputEditText(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public void setOnEmptyBackspaceListener(OnEmptyBackspaceListener listener) {
        this.emptyBackspaceListener = listener;
    }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
        InputConnection base = super.onCreateInputConnection(outAttrs);
        if (base == null) {
            return null;
        }
        return new InputConnectionWrapper(base, true) {
            @Override
            public boolean deleteSurroundingText(int beforeLength, int afterLength) {
                if (beforeLength > 0 && getText() != null && getText().length() == 0 && emptyBackspaceListener != null) {
                    emptyBackspaceListener.onEmptyBackspace(beforeLength);
                    return true;
                }
                return super.deleteSurroundingText(beforeLength, afterLength);
            }

            @Override
            public boolean deleteSurroundingTextInCodePoints(int beforeLength, int afterLength) {
                if (beforeLength > 0 && getText() != null && getText().length() == 0 && emptyBackspaceListener != null) {
                    emptyBackspaceListener.onEmptyBackspace(beforeLength);
                    return true;
                }
                return super.deleteSurroundingTextInCodePoints(beforeLength, afterLength);
            }

            @Override
            public boolean sendKeyEvent(KeyEvent event) {
                if (event != null
                        && event.getKeyCode() == KeyEvent.KEYCODE_DEL
                        && event.getAction() == KeyEvent.ACTION_DOWN
                        && getText() != null
                        && getText().length() == 0
                        && emptyBackspaceListener != null) {
                    emptyBackspaceListener.onEmptyBackspace(1);
                    return true;
                }
                return super.sendKeyEvent(event);
            }
        };
    }
}
