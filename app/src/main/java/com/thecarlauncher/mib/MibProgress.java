package com.thecarlauncher.mib;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/**
 * MIB progress line: the played part a solid ambient-coloured bar, the rest a row of white
 * dots and, where they meet, the factory knob (a dark disc with an ambient-coloured ring);
 * optionally draggable for seeking.
 */
public class MibProgress extends View {
    public interface SeekListener { void onSeek(float fraction); }

    private final Paint track = new Paint();
    private final Paint fill = new Paint();
    private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knobShade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float fraction;
    private SeekListener seek;
    private boolean dragging;

    public MibProgress(Context c) {
        super(c);
        track.setColor(0xFFE6E7EB);
        track.setAntiAlias(true);
        fill.setColor(Mib.BLUE);
        knob.setColor(0xFF010101); // dark centre, as in the factory skin
        knobShade.setColor(0x66000000);
        ring.setStyle(Paint.Style.STROKE);
    }

    public void setSeekListener(SeekListener l) { seek = l; }

    private boolean showKnob = true;
    private int fillColor;

    /** Without the knob (plain progress, e.g. software update steps). */
    public MibProgress noKnob() {
        showKnob = false;
        invalidate();
        return this;
    }

    /** Colour of the done part (0 = the ambient colour). */
    public void setFillColor(int color) {
        fillColor = color;
        invalidate();
    }

    public void setFraction(float f) {
        if (dragging) return;
        fraction = Math.max(0, Math.min(1, f));
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float h = Math.max(3, Mib.px(getContext(), 6));
        float top = (getHeight() - h) / 2f, mid = top + h / 2f;
        float k = showKnob ? Math.min(getHeight() / 2f - 1, h * 1.75f) : 0; // knob radius (factory: 14 px ring on a 4 px line)
        // The knob stays fully inside the view at 0 % and 100 %.
        float end = k + (getWidth() - 2 * k) * fraction;
        fill.setColor(fillColor != 0 ? fillColor : Mib.BLUE);
        c.drawRect(0, top, end, top + h, fill);
        // Unplayed part: dots of the line's thickness, one dot-width apart, at fixed places along
        // the line (counted from its right end): the bar and the knob move over them, they stay.
        float r = h * 0.42f, step = h * 2f;
        for (float x = getWidth() - r; x - r >= end; x -= step) c.drawCircle(x, mid, r, track);
        if (!showKnob) return;
        c.drawCircle(end, mid + h * 0.25f, k + 1, knobShade);
        c.drawCircle(end, mid, k, knob);
        // Ring in the played part's (ambient) colour around the knob.
        ring.setColor(Mib.BLUE);
        ring.setStrokeWidth(Math.max(2, h * 0.5f));
        c.drawCircle(end, mid, k - ring.getStrokeWidth() / 2f, ring);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (seek == null || !isEnabled()) return false;
        fraction = Math.max(0, Math.min(1, e.getX() / getWidth()));
        invalidate();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                getParent().requestDisallowInterceptTouchEvent(true);
                break;
            case MotionEvent.ACTION_UP:
                dragging = false;
                seek.onSeek(fraction);
                break;
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                break;
        }
        return true;
    }
}
