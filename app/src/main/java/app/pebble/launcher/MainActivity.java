package app.pebble.launcher;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ChangedPackages;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pebble Launcher: a light home screen.
 * Home: greeting, big clock, date, and a dock. Swipe up (or tap the dots) for all apps with search.
 * Long-press an app for dock / info / uninstall. Long-press the wallpaper to change the skin.
 * No services, no network, no background work, no libraries.
 */
public class MainActivity extends Activity {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int DOCK_MAX = 6;

    /** One launchable app. */
    static final class App {
        final String label;
        final String lower;
        final ComponentName cn;
        final String key;
        final ResolveInfo ri;

        App(String label, ResolveInfo ri) {
            this.label = label;
            this.lower = label.toLowerCase(Locale.ROOT);
            this.ri = ri;
            this.cn = new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name);
            this.key = cn.flattenToString();
        }
    }

    private static final class VH {
        ImageView icon;
        TextView label;
    }

    private PackageManager pm;
    private SharedPreferences prefs;
    private Skin skin;
    private float wdp;
    private long lastSeq = 0;

    private final List<App> all = new ArrayList<>();
    private final List<App> shown = new ArrayList<>();
    private final Map<String, App> byKey = new HashMap<>();
    private final Map<String, Drawable> iconCache = new HashMap<>();
    private final List<String> dockKeys = new ArrayList<>();

    private FrameLayout drawer;
    private EditText search;
    private LinearLayout dockRow;
    private TextView greet;
    private AppAdapter adapter;
    private GestureDetector gestures;

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        pm = getPackageManager();
        prefs = getSharedPreferences("pebble", MODE_PRIVATE);
        skin = Skin.ALL[Math.max(0, Math.min(prefs.getInt("skin", 0), Skin.ALL.length - 1))];
        gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 != null && e2 != null && e1.getY() - e2.getY() > dp(70)
                        && vy < -900 && Math.abs(vy) > Math.abs(vx)) {
                    openDrawer();
                    return true;
                }
                return false;
            }
        });
        loadApps();
        try {
            ChangedPackages cp = pm.getChangedPackages(0);
            if (cp != null) lastSeq = cp.getSequenceNumber();
        } catch (RuntimeException ignored) {
        }
        build();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Cheap check: only re-read the app list when Android says packages changed.
        try {
            ChangedPackages cp = pm.getChangedPackages(lastSeq);
            if (cp != null) {
                lastSeq = cp.getSequenceNumber();
                loadApps();
                refreshViews();
            }
        } catch (RuntimeException e) {
            loadApps();
            refreshViews();
        }
        if (greet != null) greet.setText(greeting());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Home button pressed while we are already showing: go back to the plain home screen.
        if (drawer != null) closeDrawerNow();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        // A launcher never exits. Back only closes the app drawer.
        if (drawer != null && drawer.getVisibility() == View.VISIBLE) closeDrawer();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (drawer != null && drawer.getVisibility() != View.VISIBLE) gestures.onTouchEvent(ev);
        return super.dispatchTouchEvent(ev);
    }

    // ---------------------------------------------------------------- data

    private void loadApps() {
        Intent q = new Intent(Intent.ACTION_MAIN, null);
        q.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> list = pm.queryIntentActivities(q, 0);
        all.clear();
        byKey.clear();
        iconCache.clear();
        for (ResolveInfo ri : list) {
            if (ri.activityInfo == null || getPackageName().equals(ri.activityInfo.packageName)) continue;
            CharSequence l = ri.loadLabel(pm);
            App a = new App(l == null ? ri.activityInfo.packageName : l.toString(), ri);
            all.add(a);
            byKey.put(a.key, a);
        }
        Collections.sort(all, new Comparator<App>() {
            @Override
            public int compare(App x, App y) {
                return x.lower.compareTo(y.lower);
            }
        });
        loadDock();
    }

    private void loadDock() {
        dockKeys.clear();
        String saved = prefs.getString("dock", null);
        if (saved == null) {
            String[] cats = {Intent.CATEGORY_APP_BROWSER, Intent.CATEGORY_APP_GALLERY,
                    Intent.CATEGORY_APP_MUSIC, Intent.CATEGORY_APP_CALCULATOR};
            for (String c : cats) {
                addDockFor(pm.resolveActivity(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, c), 0));
            }
            addDockFor(pm.resolveActivity(new Intent(Settings.ACTION_SETTINGS), 0));
            saveDock();
        } else {
            for (String k : saved.split("\\|")) {
                if (!k.isEmpty()) dockKeys.add(k);
            }
        }
    }

    private void addDockFor(ResolveInfo r) {
        if (r == null || r.activityInfo == null || "android".equals(r.activityInfo.packageName)) return;
        App a = find(new ComponentName(r.activityInfo.packageName, r.activityInfo.name).flattenToString());
        if (a != null && !dockKeys.contains(a.key) && dockKeys.size() < DOCK_MAX) dockKeys.add(a.key);
    }

    private void saveDock() {
        prefs.edit().putString("dock", TextUtils.join("|", dockKeys)).apply();
    }

    /** Find an app by exact component, or else by package. */
    private App find(String key) {
        App a = byKey.get(key);
        if (a != null) return a;
        ComponentName cn = ComponentName.unflattenFromString(key);
        if (cn == null) return null;
        for (App x : all) {
            if (x.cn.getPackageName().equals(cn.getPackageName())) return x;
        }
        return null;
    }

    private void refreshViews() {
        if (search != null) applyFilter(search.getText().toString());
        rebuildDock();
    }

    private void applyFilter(String q) {
        String t = q.trim().toLowerCase(Locale.ROOT);
        shown.clear();
        for (App a : all) {
            if (t.isEmpty() || a.lower.contains(t)) shown.add(a);
        }
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    // ---------------------------------------------------------------- UI

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private View spacer(float weight) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, 0, weight));
        return v;
    }

    private TextView text(String s, float sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private String greeting() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (h < 5) return "Burning the midnight oil";
        if (h < 12) return "Good morning";
        if (h < 17) return "Good afternoon";
        if (h < 21) return "Good evening";
        return "Good night";
    }

    private void build() {
        wdp = getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density;

        FrameLayout root = new FrameLayout(this);

        PebbleView wall = new PebbleView(this);
        wall.setSkin(skin);
        wall.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                cycleSkin();
                return true;
            }
        });
        root.addView(wall, new FrameLayout.LayoutParams(MATCH, MATCH));

        LinearLayout home = new LinearLayout(this);
        home.setOrientation(LinearLayout.VERTICAL);
        home.setGravity(Gravity.CENTER_HORIZONTAL);
        home.setPadding(dp(24), dp(24), dp(24), dp(28));

        home.addView(spacer(0.8f));

        greet = text(greeting(), 17, skin.mute);
        home.addView(greet, new LinearLayout.LayoutParams(WRAP, WRAP));

        TextClock clock = new TextClock(this);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("HH:mm");
        clock.setTextSize(wdp >= 600 ? 112 : 88);
        clock.setTextColor(skin.text);
        clock.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
        clock.setIncludeFontPadding(false);
        home.addView(clock, new LinearLayout.LayoutParams(WRAP, WRAP));

        TextClock date = new TextClock(this);
        date.setFormat12Hour("EEEE, MMMM d");
        date.setFormat24Hour("EEEE, MMMM d");
        date.setTextSize(18);
        date.setTextColor(skin.mute);
        home.addView(date, new LinearLayout.LayoutParams(WRAP, WRAP));

        home.addView(spacer(1.6f));

        dockRow = new LinearLayout(this);
        dockRow.setOrientation(LinearLayout.HORIZONTAL);
        dockRow.setGravity(Gravity.CENTER_VERTICAL);
        dockRow.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable dockBg = new GradientDrawable();
        dockBg.setColor(skin.glass);
        dockBg.setCornerRadius(dp(30));
        dockBg.setStroke(dp(1), skin.line);
        dockRow.setBackground(dockBg);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(WRAP, WRAP);
        dlp.gravity = Gravity.CENTER_HORIZONTAL;
        home.addView(dockRow, dlp);

        root.addView(home, new FrameLayout.LayoutParams(MATCH, MATCH));
        buildDrawer(root);
        setContentView(root);
        applyBars();
        applyFilter("");
        rebuildDock();
    }

    private void buildDrawer(FrameLayout root) {
        drawer = new FrameLayout(this);
        drawer.setBackgroundColor(Skin.alpha(skin.skyTop, 244));
        drawer.setVisibility(View.GONE);
        drawer.setClickable(true); // swallow touches so they don't reach the wallpaper

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(24), dp(20), dp(8));

        search = new EditText(this);
        search.setHint("Search apps");
        search.setHintTextColor(skin.mute);
        search.setTextColor(skin.text);
        search.setTextSize(17);
        search.setSingleLine(true);
        search.setImeOptions(EditorInfo.IME_ACTION_GO);
        search.setPadding(dp(18), dp(12), dp(18), dp(12));
        GradientDrawable searchBg = new GradientDrawable();
        searchBg.setColor(skin.glass);
        searchBg.setCornerRadius(dp(26));
        searchBg.setStroke(dp(1), skin.line);
        search.setBackground(searchBg);
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int a) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                applyFilter(s.toString());
            }
        });
        search.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (!shown.isEmpty()) launch(shown.get(0));
                return true;
            }
        });
        col.addView(search, new LinearLayout.LayoutParams(MATCH, WRAP));

        GridView grid = new GridView(this);
        grid.setNumColumns(Math.max(4, (int) (wdp / 104)));
        grid.setVerticalSpacing(dp(8));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setSelector(new ColorDrawable(Color.TRANSPARENT));
        grid.setVerticalScrollBarEnabled(false);
        grid.setPadding(0, dp(16), 0, dp(16));
        grid.setClipToPadding(false);
        adapter = new AppAdapter();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View v, int pos, long id) {
                if (pos >= 0 && pos < shown.size()) launch(shown.get(pos));
            }
        });
        grid.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View v, int pos, long id) {
                if (pos >= 0 && pos < shown.size()) showMenu(v, shown.get(pos));
                return true;
            }
        });
        col.addView(grid, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        drawer.addView(col, new FrameLayout.LayoutParams(MATCH, MATCH));
        root.addView(drawer, new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    @SuppressWarnings("deprecation")
    private void applyBars() {
        getWindow().setStatusBarColor(skin.skyTop);
        getWindow().setNavigationBarColor(skin.skyBottom);
        View d = getWindow().getDecorView();
        int f = d.getSystemUiVisibility();
        int lightBars = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        d.setSystemUiVisibility(skin.light ? (f | lightBars) : (f & ~lightBars));
    }

    private void cycleSkin() {
        int i = (Arrays.asList(Skin.ALL).indexOf(skin) + 1) % Skin.ALL.length;
        skin = Skin.ALL[i];
        prefs.edit().putInt("skin", i).apply();
        build();
        Toast.makeText(this, skin.name, Toast.LENGTH_SHORT).show();
    }

    // ---------------------------------------------------------------- dock

    private void rebuildDock() {
        if (dockRow == null) return;
        dockRow.removeAllViews();
        for (String k : new ArrayList<>(dockKeys)) {
            final App a = find(k);
            if (a == null) continue;
            final ImageView iv = new ImageView(this);
            iv.setImageDrawable(a.ri.loadIcon(pm));
            iv.setContentDescription(a.label);
            iv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    launch(a);
                }
            });
            iv.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    showMenu(iv, a);
                    return true;
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(54), dp(54));
            lp.setMargins(dp(7), 0, dp(7), 0);
            dockRow.addView(iv, lp);
        }
        GlyphView gv = new GlyphView(this, skin.text);
        gv.setContentDescription("All apps");
        gv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openDrawer();
            }
        });
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(54), dp(54));
        glp.setMargins(dp(7), 0, dp(7), 0);
        dockRow.addView(gv, glp);
    }

    private void toggleDock(App a) {
        if (dockKeys.contains(a.key)) {
            dockKeys.remove(a.key);
        } else if (dockKeys.size() >= DOCK_MAX) {
            Toast.makeText(this, "The dock is full. Long-press a dock icon to remove one.", Toast.LENGTH_LONG).show();
            return;
        } else {
            dockKeys.add(a.key);
        }
        saveDock();
        rebuildDock();
    }

    // ---------------------------------------------------------------- drawer and launching

    private void openDrawer() {
        drawer.animate().cancel();
        drawer.setAlpha(0f);
        drawer.setVisibility(View.VISIBLE);
        drawer.animate().alpha(1f).setDuration(140).start();
    }

    private void closeDrawer() {
        if (drawer.getVisibility() != View.VISIBLE) return;
        drawer.animate().cancel();
        hideKeyboard();
        search.setText("");
        search.clearFocus();
        drawer.animate().alpha(0f).setDuration(120).withEndAction(new Runnable() {
            @Override
            public void run() {
                drawer.setVisibility(View.GONE);
            }
        }).start();
    }

    private void closeDrawerNow() {
        drawer.animate().cancel();
        drawer.setVisibility(View.GONE);
        drawer.setAlpha(1f);
        hideKeyboard();
        search.setText("");
        search.clearFocus();
    }

    private void hideKeyboard() {
        InputMethodManager m = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (m != null) m.hideSoftInputFromWindow(search.getWindowToken(), 0);
    }

    private void launch(App a) {
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_LAUNCHER);
        i.setComponent(a.cn);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(i);
            closeDrawerNow();
        } catch (RuntimeException e) {
            Toast.makeText(this, "Can't open " + a.label, Toast.LENGTH_SHORT).show();
        }
    }

    private void startSafe(Intent i) {
        try {
            startActivity(i);
        } catch (RuntimeException e) {
            Toast.makeText(this, "That isn't available for this app.", Toast.LENGTH_SHORT).show();
        }
    }

    private void showMenu(View anchor, final App a) {
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add(0, 1, 0, dockKeys.contains(a.key) ? "Remove from dock" : "Add to dock");
        m.getMenu().add(0, 2, 1, "App info");
        m.getMenu().add(0, 3, 2, "Uninstall");
        m.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem it) {
                Uri pkg = Uri.parse("package:" + a.cn.getPackageName());
                switch (it.getItemId()) {
                    case 1:
                        toggleDock(a);
                        return true;
                    case 2:
                        startSafe(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg));
                        return true;
                    case 3:
                        startSafe(new Intent(Intent.ACTION_DELETE, pkg));
                        return true;
                    default:
                        return false;
                }
            }
        });
        m.show();
    }

    // ---------------------------------------------------------------- adapter and glyph

    private final class AppAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return shown.size();
        }

        @Override
        public Object getItem(int p) {
            return shown.get(p);
        }

        @Override
        public long getItemId(int p) {
            return p;
        }

        @Override
        public View getView(int p, View cv, ViewGroup parent) {
            VH h;
            if (cv == null) {
                LinearLayout cell = new LinearLayout(MainActivity.this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.setPadding(dp(4), dp(6), dp(4), dp(6));
                h = new VH();
                h.icon = new ImageView(MainActivity.this);
                cell.addView(h.icon, new LinearLayout.LayoutParams(dp(52), dp(52)));
                h.label = new TextView(MainActivity.this);
                h.label.setTextSize(12);
                h.label.setTextColor(skin.text);
                h.label.setSingleLine(true);
                h.label.setEllipsize(TextUtils.TruncateAt.END);
                h.label.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
                lp.topMargin = dp(6);
                cell.addView(h.label, lp);
                cell.setTag(h);
                cv = cell;
            } else {
                h = (VH) cv.getTag();
            }
            App a = shown.get(p);
            h.label.setText(a.label);
            Drawable d = iconCache.get(a.key);
            if (d == null) {
                d = a.ri.loadIcon(pm);
                iconCache.put(a.key, d);
            }
            h.icon.setImageDrawable(d);
            return cv;
        }
    }

    /** The nine-dot "all apps" button. */
    private static final class GlyphView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        GlyphView(Context c, int color) {
            super(c);
            p.setColor(color);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            float s = Math.min(w, h), r = s * 0.065f, step = s * 0.2f;
            for (int i = -1; i <= 1; i++) {
                for (int j = -1; j <= 1; j++) {
                    c.drawCircle(w / 2f + i * step, h / 2f + j * step, r, p);
                }
            }
        }
    }
}
