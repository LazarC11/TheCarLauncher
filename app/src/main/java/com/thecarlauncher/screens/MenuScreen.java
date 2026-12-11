package com.thecarlauncher.screens;

import android.content.Intent;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import com.thecarlauncher.LauncherActivity;
import com.thecarlauncher.R;
import com.thecarlauncher.apps.AppRepository;
import com.thecarlauncher.mib.Mib;
import com.thecarlauncher.mib.MibPager;
import com.thecarlauncher.mib.MibTile;
import com.thecarlauncher.util.Prefs;

import java.util.List;

/**
 * The MENU page: 4×2 tiles, then pages of favourite apps (8 tiles each, as many pages as needed;
 * the Favourites folder first), page dots at the bottom.
 */
public class MenuScreen extends Screen implements AppRepository.Listener {
    private MibPager pager;
    private LinearLayout dots;
    /** Favourites shown on the pages after the first, to rebuild only when they change. */
    private String favShown;

    public MenuScreen(LauncherActivity act) {
        super(act);
    }

    @Override
    public String title() { return "MENU"; }

    @Override
    protected View create(ViewGroup parent) {
        FrameLayout root = new FrameLayout(act);
        pager = new MibPager(act);
        Grid main = new Grid();
        main.add(tile(Mib.t(act, "Radio", "Radio"), R.drawable.ui_tile_radio, new Runnable() {
            public void run() { act.openRadio(); }
        }));
        main.add(tile(Mib.t(act, "Mediji", "Media"), R.drawable.ui_tile_media, new Runnable() {
            public void run() { act.show(LauncherActivity.MEDIA, true); }
        }));
        main.add(tile(Mib.t(act, "Aplikacije", "Apps"), R.drawable.ui_tile_apps, new Runnable() {
            public void run() { act.show(LauncherActivity.APPS, true); }
        }));
        main.add(tile("App-Connect", R.drawable.ui_tile_appconnect, new Runnable() {
            public void run() { act.openProjection(); }
        }));
        main.add(tile(Mib.t(act, "Telefon", "Phone"), R.drawable.ui_tile_phone, new Runnable() {
            public void run() { act.openPhone(); }
        }));
        main.add(tile(Mib.t(act, "Vozilo", "Vehicle"), R.drawable.ui_tile_car, new Runnable() {
            public void run() { act.show(LauncherActivity.VEHICLE, true); }
        }));
        main.add(tile(Mib.t(act, "Navigacija", "Navigation"), R.drawable.ui_tile_nav, new Runnable() {
            public void run() { act.openNavigation(); }
        }));
        main.add(tile(Mib.t(act, "Podešavanja", "Setup"), R.drawable.ui_tile_settings, new Runnable() {
            public void run() { act.show(LauncherActivity.SETTINGS, true); }
        }));
        pager.addView(main);
        root.addView(pager);

        dots = new LinearLayout(act);
        dots.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Mib.px(act, 20), Gravity.BOTTOM);
        dl.bottomMargin = Mib.px(act, 16);
        root.addView(dots, dl);
        pager.setListener(new MibPager.Listener() {
            @Override
            public void onPage(int page) {
                updateDots(page);
            }
        });
        buildFavourites();
        return root;
    }

    private MibTile tile(String label, int icon, final Runnable r) {
        MibTile t = MibTile.artwork(act, label, icon);
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                r.run();
            }
        });
        return t;
    }

    private void buildFavourites() {
        List<AppRepository.App> favs = AppRepository.get(act).favourites();
        StringBuilder sig = new StringBuilder();
        boolean mib = Prefs.bool(act, Prefs.MIB_ICONS, true);
        for (AppRepository.App a : favs) sig.append(a.key()).append(a.tile != null ? "+|" : "|");
        sig.append(Mib.t(act, "Omiljene", "Favourites")).append(mib);
        if (sig.toString().equals(favShown)) return;
        favShown = sig.toString();

        // Folder first, then the apps, then "Add"; 8 tiles a page, as many pages as that takes.
        List<View> tiles = new java.util.ArrayList<>();
        MibTile folder = mib ? MibTile.artwork(act, Mib.t(act, "Omiljene", "Favourites"),
                com.thecarlauncher.apps.IconStyler.resTile(act, R.drawable.ui_ic_folder))
                : new MibTile(act, Mib.t(act, "Omiljene", "Favourites"), R.drawable.ui_ic_folder);
        folder.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act.openFolder();
            }
        });
        tiles.add(folder);
        for (final AppRepository.App a : favs) {
            MibTile t = a.tile != null ? MibTile.artwork(act, a.label, a.tile) : new MibTile(act, a.label, a.icon, true);
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    AppRepository.launch(act, a);
                }
            });
            tiles.add(t);
        }
        MibTile add = mib ? MibTile.artwork(act, Mib.t(act, "Dodaj", "Add"),
                com.thecarlauncher.apps.IconStyler.resTile(act, R.drawable.ui_ic_plus))
                : new MibTile(act, Mib.t(act, "Dodaj", "Add"), R.drawable.ui_ic_plus);
        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act.show(LauncherActivity.APPS, true);
            }
        });
        tiles.add(add);

        int keep = pager.page();
        while (pager.getChildCount() > 1) pager.removeViewAt(pager.getChildCount() - 1);
        Grid page = null;
        for (int i = 0; i < tiles.size(); i++) {
            if (i % 8 == 0) {
                page = new Grid();
                pager.addView(page);
            }
            page.add(tiles.get(i));
        }
        buildDots();
        if (keep >= pager.getChildCount()) pager.setPage(pager.getChildCount() - 1);
    }

    private void buildDots() {
        dots.removeAllViews();
        for (int i = 0; i < pager.getChildCount(); i++) {
            View d = new View(act);
            // The factory dot picture (26×24) has its own spacing around the dot.
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Mib.px(act, 26), Mib.px(act, 24));
            dots.addView(d, lp);
        }
        updateDots(pager.page());
    }

    private void updateDots(int page) {
        for (int i = 0; i < dots.getChildCount(); i++) Mib.pageDot(dots.getChildAt(i), i == page);
    }

    @Override
    public void onShow() {
        AppRepository.get(act).addListener(this);
        buildFavourites();
    }

    @Override
    public void onHide() {
        AppRepository.get(act).removeListener(this);
    }

    @Override
    public boolean onBack() {
        if (pager.page() != 0) {
            pager.setPage(0);
            return true;
        }
        return false;
    }

    @Override
    public void onAppsChanged() {
        buildFavourites();
    }

    /** 4×2 tile grid laid out with MIB proportions. */
    private class Grid extends ViewGroup {
        Grid() {
            super(act);
        }

        void add(View v) {
            addView(v);
        }

        @Override
        protected void onMeasure(int w, int h) {
            int W = MeasureSpec.getSize(w), H = MeasureSpec.getSize(h);
            int padX = (int) (W * 0.085f), gapX = (int) (W * 0.045f);
            int tileW = (W - 2 * padX - 3 * gapX) / 4;
            int cap = Mib.px(act, 50), lineH = Math.max(2, Mib.px(act, 3));
            int usable = H - Mib.px(act, 50) - Mib.px(act, 40); // top margin + dots
            int gapY = Mib.px(act, 18);
            int cellH = Math.min((int) (tileW * 0.73f) + lineH + cap, (usable - gapY) / 2);
            for (int i = 0; i < getChildCount(); i++) {
                getChildAt(i).measure(MeasureSpec.makeMeasureSpec(tileW, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(cellH, MeasureSpec.EXACTLY));
            }
            setMeasuredDimension(W, H);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int W = r - l, H = b - t;
            int padX = (int) (W * 0.085f), gapX = (int) (W * 0.045f);
            if (getChildCount() == 0) return;
            int tileW = getChildAt(0).getMeasuredWidth(), cellH = getChildAt(0).getMeasuredHeight();
            int gapY = Mib.px(act, 18);
            int total = 2 * cellH + gapY;
            int top = Math.max(Mib.px(act, 20), (H - Mib.px(act, 44) - total) / 2);
            for (int i = 0; i < getChildCount() && i < 8; i++) {
                int col = i % 4, row = i / 4;
                int x = padX + col * (tileW + gapX), y = top + row * (cellH + gapY);
                getChildAt(i).layout(x, y, x + tileW, y + cellH);
            }
        }
    }
}
