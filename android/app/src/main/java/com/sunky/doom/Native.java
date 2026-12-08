package com.sunky.doom;

/** The C engine (libdoom.so). Constants mirror cpp/port.h. */
final class Native {
    static final int RATE = 44100;
    static final int WIDTH = 320, HEIGHT = 200;

    static final int MENU = 1, PROMPT = 2, LEVEL = 4, MAP = 8, TYPING = 16,
            BETWEEN = 32, QUIT = 64;

    static {
        System.loadLibrary("doom");
    }

    static native void start(String wadDir, String homeDir);
    static native void key(boolean down, int doomKey);
    static native void turn(int dx);
    static native void move(float forward, float side);
    static native void weapon(int direction);
    static native void pause(boolean paused);
    static native int state();
    static native int frame(int[] argb, int lastFrame);
    static native void audio(short[] stereo);

    private Native() {}
}
