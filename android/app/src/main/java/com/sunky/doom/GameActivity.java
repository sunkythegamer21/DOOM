package com.sunky.doom;

import android.app.Activity;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Bundle;
import android.os.Process;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

public class GameActivity extends Activity {
    static final String WAD_DIR = "wadDir", HOME_DIR = "homeDir";

    private GameView view;
    private Thread audioThread;
    private volatile boolean audioRunning;
    private boolean triggerDown;
    private int hatX, hatY;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        String wadDir = getIntent().getStringExtra(WAD_DIR);
        String homeDir = getIntent().getStringExtra(HOME_DIR);
        if (wadDir == null || homeDir == null) {
            finish();
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        view = new GameView(this, this::finish);
        setContentView(view);
        Native.start(wadDir, homeDir);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (view == null) return;
        Native.pause(false);
        startAudio();
    }

    @Override
    protected void onPause() {
        if (view != null) {
            view.releaseAll();
            view.setGamepadTurn(0);
            Native.move(0, 0);
            stopAudio();
            Native.pause(true);
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (isFinishing()) {
            Process.killProcess(Process.myPid());
        }
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }

    // ---- audio ------------------------------------------------------------

    private void startAudio() {
        audioRunning = true;
        audioThread = new Thread(() -> {
            int min = AudioTrack.getMinBufferSize(Native.RATE,
                    AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            AudioTrack track = new AudioTrack(AudioManager.STREAM_MUSIC, Native.RATE,
                    AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(min, 8192), AudioTrack.MODE_STREAM);
            if (track.getState() != AudioTrack.STATE_INITIALIZED) {
                return;
            }
            short[] chunk = new short[1024];
            track.play();
            while (audioRunning) {
                Native.audio(chunk);
                track.write(chunk, 0, chunk.length);
            }
            track.release();
        }, "audio");
        audioThread.start();
    }

    private void stopAudio() {
        audioRunning = false;
        if (audioThread != null) {
            try {
                audioThread.join(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            audioThread = null;
        }
    }

    // ---- keyboard, gamepad and the Android back button --------------------

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        int code = e.getKeyCode();

        if (code == KeyEvent.KEYCODE_BUTTON_L1 || code == KeyEvent.KEYCODE_BUTTON_R1) {
            if (down && e.getRepeatCount() == 0) {
                Native.weapon(code == KeyEvent.KEYCODE_BUTTON_R1 ? 1 : -1);
            }
            return true;
        }

        int key = translate(e);
        if (key == 0) {
            return super.dispatchKeyEvent(e);   // volume and so on
        }
        if (!down || e.getRepeatCount() == 0) {
            Native.key(down, key);
        }
        return true;
    }

    private int translate(KeyEvent e) {
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
            case KeyEvent.KEYCODE_BUTTON_START:
                return Keys.ESCAPE;
            case KeyEvent.KEYCODE_BUTTON_A:
                return view.inMenu() ? Keys.ENTER : Keys.USE;
            case KeyEvent.KEYCODE_BUTTON_B:
                return view.inMenu() ? Keys.BACKSPACE : Keys.USE;
            case KeyEvent.KEYCODE_BUTTON_X:
                return view.inMenu() ? 'y' : Keys.FIRE;
            case KeyEvent.KEYCODE_BUTTON_Y:
            case KeyEvent.KEYCODE_BUTTON_SELECT:
            case KeyEvent.KEYCODE_TAB:
                return Keys.TAB;
            case KeyEvent.KEYCODE_BUTTON_R2:
            case KeyEvent.KEYCODE_CTRL_LEFT:
            case KeyEvent.KEYCODE_CTRL_RIGHT:
                return Keys.FIRE;
            case KeyEvent.KEYCODE_DPAD_UP:
                return Keys.UP;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return Keys.DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return Keys.LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return Keys.RIGHT;
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_DPAD_CENTER:
                return Keys.ENTER;
            case KeyEvent.KEYCODE_DEL:
                return Keys.BACKSPACE;
            case KeyEvent.KEYCODE_SHIFT_LEFT:
            case KeyEvent.KEYCODE_SHIFT_RIGHT:
                return Keys.SHIFT;
            case KeyEvent.KEYCODE_ALT_LEFT:
            case KeyEvent.KEYCODE_ALT_RIGHT:
                return Keys.ALT;
            default:
                int c = e.getUnicodeChar(0);
                return c >= 32 && c < 127 ? Character.toLowerCase(c) : 0;
        }
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if (view == null || (e.getSource() & InputDevice.SOURCE_JOYSTICK)
                != InputDevice.SOURCE_JOYSTICK || e.getAction() != MotionEvent.ACTION_MOVE) {
            return super.dispatchGenericMotionEvent(e);
        }
        Native.move(GameView.deadZone(-e.getAxisValue(MotionEvent.AXIS_Y)),
                GameView.deadZone(e.getAxisValue(MotionEvent.AXIS_X)));
        view.setGamepadTurn(GameView.deadZone(e.getAxisValue(MotionEvent.AXIS_Z)));

        boolean trigger = Math.max(e.getAxisValue(MotionEvent.AXIS_RTRIGGER),
                e.getAxisValue(MotionEvent.AXIS_GAS)) > 0.4f;
        if (trigger != triggerDown) {
            triggerDown = trigger;
            Native.key(trigger, Keys.FIRE);
        }

        int x = Math.round(e.getAxisValue(MotionEvent.AXIS_HAT_X));
        int y = Math.round(e.getAxisValue(MotionEvent.AXIS_HAT_Y));
        if (x != hatX) {
            if (hatX != 0) Native.key(false, hatX < 0 ? Keys.LEFT : Keys.RIGHT);
            if (x != 0) Native.key(true, x < 0 ? Keys.LEFT : Keys.RIGHT);
            hatX = x;
        }
        if (y != hatY) {
            if (hatY != 0) Native.key(false, hatY < 0 ? Keys.UP : Keys.DOWN);
            if (y != 0) Native.key(true, y < 0 ? Keys.UP : Keys.DOWN);
            hatY = y;
        }
        return true;
    }
}
