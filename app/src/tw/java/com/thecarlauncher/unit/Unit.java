package com.thecarlauncher.unit;

/**
 * Build for TopWay units (TS9 / TS10 / TS18, com.tw.* system apps, the firmware's
 * android.tw.john.TWUtil). The radio and the audio source go through TWUtil (media.TwService);
 * Bluetooth music through Android's media sessions.
 */
public final class Unit {
    public static final String ID = "tw";
    public static final String NAME = "TopWay / TS";
    public static final boolean QF = false;
    /** Radio and Bluetooth music through the unit's android.car "car" service. */
    public static final boolean CAR = false;
    /** Radio and Bluetooth music through the SYU / FYT MainServer (com.syu.ms). */
    public static final boolean SYU = false;

    private Unit() {}
}
