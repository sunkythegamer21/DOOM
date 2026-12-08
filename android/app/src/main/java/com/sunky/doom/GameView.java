package com.sunky.doom;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Build;
import android.util.SparseArray;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.util.ArrayList;
import java.util.List;

/** Draws the game picture and the touch controls, and reads the fingers. */
final class GameView extends SurfaceView implements SurfaceHolder.Callback, Runnable {

    private static final int HOLD_KEY = 0, PREV_WEAPON = 1, NEXT_WEAPON = 2;
    private static final int PLAY = 0, MENU = 1, PROMPT = 2, TITLE = 3, BETWEEN = 4;

    private static final class Button {
        final String label;
        final int action, key;
        final float x, y, r;
        int held;

        Button(String label, int action, int key, float x, float y, float r) {
            this.label = label;
            this.action = action;
            this.key = key;
            this.x = x;
            this.y = y;
            this.r = r;
        }
    }

    /** What one finger is doing. */
    private static final class Finger {
        Button button;
        boolean stick, look;
        float startX, startY, x, y;
    }

    private final Runnable onQuit;
    private final Bitmap bitmap =
            Bitmap.createBitmap(Native.WIDTH, Native.HEIGHT, Bitmap.Config.ARGB_8888);
    private final int[] pixels = new int[Native.WIDTH * Native.HEIGHT];
    private final Paint picture = new Paint();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect target = new Rect();

    private final List<Button> buttons = new ArrayList<>();
    private final SparseArray<Finger> fingers = new SparseArray<>();
    private int mode = TITLE;
    private int width, height;
    private float turnRest;
    private volatile float gamepadTurn;

    private volatile boolean running;
    private Thread thread;

    GameView(Context context, Runnable onQuit) {
        super(context);
        this.onQuit = onQuit;
        getHolder().addCallback(this);
        setFocusable(true);
        picture.setFilterBitmap(false);
        line.setStyle(Paint.Style.STROKE);
        text.setTextAlign(Paint.Align.CENTER);
        text.setFakeBoldText(true);
    }

    // ---- surface ----------------------------------------------------------

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        running = true;
        thread = new Thread(this, "render");
        thread.start();
    }

    @Override
    public synchronized void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {
        width = w;
        height = h;
        // 320x200 was shown on 4:3 monitors
        int gw = Math.min(w, h * 4 / 3);
        int gh = gw * 3 / 4;
        target.set((w - gw) / 2, (h - gh) / 2, (w + gw) / 2, (h + gh) / 2);
        releaseAll();
        layoutButtons();
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        running = false;
        try {
            thread.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void run() {
        int last = -1;
        while (running) {
            long begin = System.currentTimeMillis();
            int state = Native.state();
            if ((state & Native.QUIT) != 0) {
                post(onQuit);
                return;
            }
            int frame = Native.frame(pixels, last);
            if (frame != last) {
                bitmap.setPixels(pixels, 0, Native.WIDTH, 0, 0, Native.WIDTH, Native.HEIGHT);
                last = frame;
            }
            if (gamepadTurn != 0) {
                Native.turn((int) (gamepadTurn * 24));
            }
            draw(state);
            long left = 16 - (System.currentTimeMillis() - begin);
            if (left > 0) {
                try {
                    Thread.sleep(left);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }
    }

    private void draw(int state) {
        SurfaceHolder holder = getHolder();
        Canvas c = Build.VERSION.SDK_INT >= 26 ? holder.lockHardwareCanvas() : holder.lockCanvas();
        if (c == null) {
            return;
        }
        try {
            synchronized (this) {
                setMode(modeFor(state));
                c.drawColor(Color.BLACK);
                c.drawBitmap(bitmap, null, target, picture);
                drawControls(c);
            }
        } finally {
            holder.unlockCanvasAndPost(c);
        }
    }

    // ---- controls ---------------------------------------------------------

    private static int modeFor(int state) {
        if ((state & Native.PROMPT) != 0) return PROMPT;
        if ((state & Native.MENU) != 0) return MENU;
        if ((state & Native.LEVEL) != 0) return PLAY;
        if ((state & Native.BETWEEN) != 0) return BETWEEN;
        return TITLE;
    }

    private void setMode(int newMode) {
        if (newMode != mode) {
            releaseAll();
            mode = newMode;
            layoutButtons();
        }
    }

    private void add(String label, int action, int key, float x, float y, float r) {
        buttons.add(new Button(label, action, key, x, y, r));
    }

    private void layoutButtons() {
        buttons.clear();
        float u = height / 10f, w = width, h = height;
        if (mode == PLAY) {
            add("FUEGO", HOLD_KEY, Keys.FIRE, w - 1.9f * u, h - 3.2f * u, 1.35f * u);
            add("USAR", HOLD_KEY, Keys.USE, w - 4.5f * u, h - 1.7f * u, 0.95f * u);
            add("ARMA -", PREV_WEAPON, 0, w - 3.4f * u, 1.1f * u, 0.8f * u);
            add("ARMA +", NEXT_WEAPON, 0, w - 1.4f * u, 1.1f * u, 0.8f * u);
            add("MENU", HOLD_KEY, Keys.ESCAPE, 1.1f * u, 1.1f * u, 0.75f * u);
            add("MAPA", HOLD_KEY, Keys.TAB, 2.9f * u, 1.1f * u, 0.75f * u);
        } else if (mode == MENU) {
            float x = 3.0f * u, y = h - 3.0f * u;
            add("▲", HOLD_KEY, Keys.UP, x, y - 1.7f * u, 0.9f * u);
            add("▼", HOLD_KEY, Keys.DOWN, x, y + 1.7f * u, 0.9f * u);
            add("◀", HOLD_KEY, Keys.LEFT, x - 1.7f * u, y, 0.9f * u);
            add("▶", HOLD_KEY, Keys.RIGHT, x + 1.7f * u, y, 0.9f * u);
            add("OK", HOLD_KEY, Keys.ENTER, w - 1.9f * u, h - 3.2f * u, 1.2f * u);
            add("ATRAS", HOLD_KEY, Keys.BACKSPACE, w - 4.5f * u, h - 1.7f * u, 0.95f * u);
            add("CERRAR", HOLD_KEY, Keys.ESCAPE, 1.2f * u, 1.1f * u, 0.8f * u);
        } else if (mode == PROMPT) {
            add("SI", HOLD_KEY, 'y', w - 1.9f * u, h - 3.2f * u, 1.2f * u);
            add("NO", HOLD_KEY, 'n', 1.9f * u, h - 3.2f * u, 1.2f * u);
        } else if (mode == BETWEEN) {
            add("MENU", HOLD_KEY, Keys.ESCAPE, 1.1f * u, 1.1f * u, 0.75f * u);
        }
    }

    private void drawControls(Canvas c) {
        float u = height / 10f;
        line.setStrokeWidth(u * 0.06f);
        line.setColor(0x80FFFFFF);
        for (Button b : buttons) {
            fill.setColor(b.held > 0 ? 0x90FFB000 : 0x40000000);
            c.drawCircle(b.x, b.y, b.r, fill);
            c.drawCircle(b.x, b.y, b.r, line);
            text.setColor(0xD0FFFFFF);
            text.setTextSize(Math.min(b.r * 0.55f, u * 0.55f));
            c.drawText(b.label, b.x, b.y + text.getTextSize() * 0.35f, text);
        }
        for (int i = 0; i < fingers.size(); i++) {
            Finger f = fingers.valueAt(i);
            if (f.stick) {
                fill.setColor(0x30FFFFFF);
                c.drawCircle(f.startX, f.startY, 1.6f * u, fill);
                fill.setColor(0x90FFFFFF);
                c.drawCircle(f.x, f.y, 0.6f * u, fill);
            }
        }
    }

    @Override
    public synchronized boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        int index = e.getActionIndex();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                press(e.getPointerId(index), e.getX(index), e.getY(index));
                break;
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < e.getPointerCount(); i++) {
                    drag(e.getPointerId(i), e.getX(i), e.getY(i));
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                release(e.getPointerId(index));
                break;
            case MotionEvent.ACTION_CANCEL:
                releaseAll();
                break;
            default:
                break;
        }
        return true;
    }

    private void press(int id, float x, float y) {
        release(id);
        Finger f = new Finger();
        f.startX = f.x = x;
        f.startY = f.y = y;

        for (Button b : buttons) {
            // a little slack around each circle
            if (Math.hypot(x - b.x, y - b.y) <= b.r * 1.15f) {
                f.button = b;
                break;
            }
        }

        if (f.button != null) {
            if (f.button.action == HOLD_KEY) {
                if (f.button.held++ == 0) {
                    Native.key(true, f.button.key);
                }
                f.look = f.button.key == Keys.FIRE;   // aim while shooting
            } else {
                f.button.held++;
                Native.weapon(f.button.action == NEXT_WEAPON ? 1 : -1);
            }
        } else if (mode == PLAY) {
            if (x < width * 0.45f && !hasStick()) {
                f.stick = true;
            } else {
                f.look = true;
            }
        } else if (mode == TITLE) {
            tap(Keys.ESCAPE);
        } else if (mode == BETWEEN) {
            tap(Keys.USE);
        }
        fingers.put(id, f);
    }

    private boolean hasStick() {
        for (int i = 0; i < fingers.size(); i++) {
            if (fingers.valueAt(i).stick) return true;
        }
        return false;
    }

    private void drag(int id, float x, float y) {
        Finger f = fingers.get(id);
        if (f == null) return;
        if (f.look) {
            // half a screen of swiping is roughly half a turn
            turnRest += (x - f.x) * 8000f / width;
            int whole = (int) turnRest;
            turnRest -= whole;
            if (whole != 0) Native.turn(whole);
        }
        f.x = x;
        f.y = y;
        if (f.stick) {
            float r = 1.6f * height / 10f;
            float dx = x - f.startX, dy = y - f.startY;
            float len = (float) Math.hypot(dx, dy);
            if (len > r) {
                dx *= r / len;
                dy *= r / len;
                f.x = f.startX + dx;
                f.y = f.startY + dy;
            }
            Native.move(deadZone(-dy / r), deadZone(dx / r));
        }
    }

    static float deadZone(float v) {
        return Math.abs(v) < 0.15f ? 0 : v;
    }

    private static void tap(int key) {
        Native.key(true, key);
        Native.key(false, key);
    }

    private void release(int id) {
        Finger f = fingers.get(id);
        if (f == null) return;
        fingers.remove(id);
        if (f.button != null && --f.button.held == 0 && f.button.action == HOLD_KEY) {
            Native.key(false, f.button.key);
        }
        if (f.stick) {
            Native.move(0, 0);
        }
    }

    synchronized void releaseAll() {
        while (fingers.size() > 0) {
            release(fingers.keyAt(0));
        }
    }

    // ---- gamepad helpers ---------------------------------------------------

    boolean inMenu() {
        int state = Native.state();
        return (state & (Native.MENU | Native.PROMPT)) != 0;
    }

    void setGamepadTurn(float amount) {
        gamepadTurn = amount;
    }
}
