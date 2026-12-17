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

    /** The tab's own back key in its soft-key bar (closes a list or sub-page first, then the tab). */
    protected void addBackKey(com.thecarlauncher.mib.MibBar bar) {
        bar.add(com.thecarlauncher.mib.Mib.t(act, "Nazad", "Back"), com.thecarlauncher.R.drawable.ui_ic_back,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (!onBack()) act.goBack();
                    }
                });
    }

    protected abstract View create(ViewGroup parent);

    public abstract String title();

    public void onShow() {}

    public void onHide() {}

    public void onDestroy() {}

    /** True when the page draws its own back key (then the status bar shows none). */
    public boolean hasOwnBack() { return false; }

    /** Return true if the back press was handled inside the screen. */
    public boolean onBack() { return false; }

    /** Called when permissions change, so screens can reload data. */
    public void onPermissionsChanged() {}
}
