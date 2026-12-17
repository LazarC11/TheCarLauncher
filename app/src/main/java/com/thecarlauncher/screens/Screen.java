package com.thecarlauncher.screens;

import android.view.View;
import android.view.ViewGroup;

import com.thecarlauncher.LauncherActivity;

/** One full page of the launcher (Home, Navigation, Media, Apps, Settings). */
public abstract class Screen {
    protected final LauncherActivity act;
    protected final int accent;
    private View view;

    protected Screen(LauncherActivity act) {
        this.act = act;
        this.accent = act.accent();
    }

    public final View view(ViewGroup parent) {
        if (view == null) view = create(parent);
        return view;
    }

    public final boolean isCreated() { return view != null; }

    /**
     * A menu inside this tab opens or closes: the page flips around a horizontal line across its
     * middle, changing to the new menu while edge-on (the factory swivel).
     */
    protected void swivel(boolean back, Runnable change) {
        com.thecarlauncher.mib.Mib.swivel(view, back, change);
    }

    protected abstract View create(ViewGroup parent);

    public abstract String title();

    public void onShow() {}

    public void onHide() {}

    public void onDestroy() {}

    /** True when the page draws its own back key (then the status bar shows none). */
    public boolean hasOwnBack() { return false; }

    /**
     * The page shows its own back key in its corner (Setup, Sound, …). Pages without one get the
     * back key at the left end of the status bar.
     */
    public boolean hasCornerBack() { return false; }

    /** Return true if the back press was handled inside the screen. */
    public boolean onBack() { return false; }

    /** Called when permissions change, so screens can reload data. */
    public void onPermissionsChanged() {}
}
