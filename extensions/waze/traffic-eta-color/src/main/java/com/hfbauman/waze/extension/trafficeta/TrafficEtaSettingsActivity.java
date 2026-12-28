package com.hfbauman.waze.extension.trafficeta;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * In-app settings screen for the Android Auto traffic-colored ETA patch.
 * Opened from Settings > Forsigh Patches > Android Auto traffic ETA.
 * All changes save immediately and apply live on the next ETA update.
 */
public final class TrafficEtaSettingsActivity extends Activity {

    private static final String EXTRA_BG = "host_bg";
    private static final String EXTRA_TEXT = "host_text";
    private static final String EXTRA_ACCENT = "host_accent";
    private static final String EXTRA_NIGHT = "host_night";

    private static final String[] CLEAR_COLOR_LABELS = {
            "Green (Google Maps style)",
            "Default (Waze stock)",
    };

    private static final String[] SENSITIVITY_LABELS = {
            "Relaxed (~4 min yellow, 8\u201315 min red)",
            "Normal (~2 min yellow, 5\u201310 min red)",
            "Sensitive (~1 min yellow, 3\u20136 min red)",
    };

    private boolean night;
    private int bgColor;
    private int textColor;
    private int mutedColor;
    private int accentColor;

    private int dp(float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        resolvePalette(getIntent());

        getWindow().setStatusBarColor(bgColor);
        getWindow().setNavigationBarColor(bgColor);
        int ui = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (Build.VERSION.SDK_INT >= 26) {
            ui |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(night ? 0 : ui);

        final FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(bgColor);

        final ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);

        final int bottomBase = dp(24);
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View view, WindowInsets insets) {
                int top = insets.getSystemWindowInsetTop();
                int bottom = insets.getSystemWindowInsetBottom();
                view.setPadding(0, top, 0, 0);
                scroll.setPadding(0, 0, 0, bottomBase + bottom);
                return insets;
            }
        });

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(bgColor);
        page.addView(header());

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);

        list.addView(switchRow(
                "Traffic-colored ETA",
                "Colors Android Auto remaining time based on route traffic.",
                TrafficEtaColor.KEY_ENABLED,
                true));

        list.addView(clearColorRow());
        list.addView(sensitivityRow());

        list.addView(switchRow(
                "Debug logging",
                "Logs route traffic state and ETA color decisions to logcat (tag: WazeTrafficEta).",
                TrafficEtaColor.KEY_DEBUG_LOGGING,
                false));

        TextView note = text(
                "Changes apply automatically on the next ETA update \u2014 no restart needed.",
                13, mutedColor, false);
        note.setPadding(dp(20), dp(18), dp(20), dp(12));
        list.addView(note);

        scroll.addView(list);
        page.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
    }

    private void resolvePalette(Intent intent) {
        boolean systemNight = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        night = intent != null && intent.hasExtra(EXTRA_NIGHT)
                ? intent.getBooleanExtra(EXTRA_NIGHT, systemNight)
                : systemNight;
        int defaultBg = night ? Color.parseColor("#202124") : Color.WHITE;
        int defaultText = night ? Color.WHITE : Color.parseColor("#202124");
        int defaultAccent = Color.parseColor("#0099FF");

        bgColor = intent != null && intent.hasExtra(EXTRA_BG)
                ? intent.getIntExtra(EXTRA_BG, defaultBg) : defaultBg;
        textColor = intent != null && intent.hasExtra(EXTRA_TEXT)
                ? intent.getIntExtra(EXTRA_TEXT, defaultText) : defaultText;
        accentColor = intent != null && intent.hasExtra(EXTRA_ACCENT)
                ? intent.getIntExtra(EXTRA_ACCENT, defaultAccent) : defaultAccent;
        mutedColor = night ? Color.parseColor("#9AA0A6") : Color.parseColor("#5F6368");
    }

    private View header() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(8), dp(10), dp(16), dp(10));

        TextView back = text("\u2039", 30, textColor, false);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription("Back");
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));

        TextView title = text("Android Auto traffic ETA", 20, textColor, true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        params.leftMargin = dp(8);
        header.addView(title, params);
        return header;
    }

    private View switchRow(final String title, String summary, final String key, boolean fallback) {
        LinearLayout row = rowShell();
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(text(title, 17, textColor, false));
        TextView sub = text(summary, 13, mutedColor, false);
        sub.setPadding(0, dp(3), 0, 0);
        column.addView(sub);
        row.addView(column, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final boolean[] on = {TrafficEtaColor.prefs(this).getBoolean(key, fallback)};
        final View thumb = new View(this);
        final GradientDrawable track = new GradientDrawable();
        track.setCornerRadius(dp(15));
        FrameLayout toggle = new FrameLayout(this);
        toggle.setBackground(track);
        GradientDrawable thumbShape = new GradientDrawable();
        thumbShape.setShape(GradientDrawable.OVAL);
        thumbShape.setColor(Color.WHITE);
        thumb.setBackground(thumbShape);
        FrameLayout.LayoutParams thumbParams = new FrameLayout.LayoutParams(
                dp(22), dp(22), Gravity.CENTER_VERTICAL);
        thumbParams.leftMargin = dp(4);
        toggle.addView(thumb, thumbParams);
        LinearLayout.LayoutParams toggleParams = new LinearLayout.LayoutParams(dp(52), dp(30));
        toggleParams.leftMargin = dp(16);
        row.addView(toggle, toggleParams);
        paintSwitch(track, thumb, on[0]);
        toggle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        describe(row, title, on[0]);

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                on[0] = !on[0];
                paintSwitch(track, thumb, on[0]);
                describe(row, title, on[0]);
                TrafficEtaColor.prefs(TrafficEtaSettingsActivity.this)
                        .edit()
                        .putBoolean(key, on[0])
                        .apply();
                TrafficEtaColor.onSettingsChanged();
            }
        });
        return row;
    }

    private View clearColorRow() {
        LinearLayout row = rowShell();
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(text("Clear traffic color", 17, textColor, false));
        final boolean initialGreen = TrafficEtaColor.useGreenWhenClear();
        final TextView sub = text(CLEAR_COLOR_LABELS[initialGreen ? 0 : 1], 13, mutedColor, false);
        sub.setPadding(0, dp(3), 0, 0);
        column.addView(sub);
        row.addView(column, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(chevron(), new LinearLayout.LayoutParams(dp(32), dp(32)));

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int selected = TrafficEtaColor.useGreenWhenClear() ? 0 : 1;
                new AlertDialog.Builder(TrafficEtaSettingsActivity.this,
                        android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Clear traffic color")
                        .setSingleChoiceItems(CLEAR_COLOR_LABELS, selected,
                                new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface dialog, int which) {
                                        boolean useGreen = which == 0;
                                        TrafficEtaColor.prefs(TrafficEtaSettingsActivity.this)
                                                .edit()
                                                .putBoolean(TrafficEtaColor.KEY_CLEAR_GREEN, useGreen)
                                                .apply();
                                        TrafficEtaColor.onSettingsChanged();
                                        sub.setText(CLEAR_COLOR_LABELS[which]);
                                        dialog.dismiss();
                                    }
                                })
                        .show();
            }
        });
        return row;
    }

    private View sensitivityRow() {
        LinearLayout row = rowShell();
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(text("Traffic sensitivity", 17, textColor, false));
        final TextView sub = text(SENSITIVITY_LABELS[TrafficEtaColor.sensitivityLevel()],
                13, mutedColor, false);
        sub.setPadding(0, dp(3), 0, 0);
        column.addView(sub);
        row.addView(column, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(chevron(), new LinearLayout.LayoutParams(dp(32), dp(32)));

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int selected = TrafficEtaColor.sensitivityLevel();
                new AlertDialog.Builder(TrafficEtaSettingsActivity.this,
                        android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Traffic sensitivity")
                        .setSingleChoiceItems(SENSITIVITY_LABELS, selected,
                                new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface dialog, int which) {
                                        TrafficEtaColor.prefs(TrafficEtaSettingsActivity.this)
                                                .edit()
                                                .putInt(TrafficEtaColor.KEY_SENSITIVITY, which)
                                                .apply();
                                        TrafficEtaColor.onSettingsChanged();
                                        sub.setText(SENSITIVITY_LABELS[which]);
                                        dialog.dismiss();
                                    }
                                })
                        .show();
            }
        });
        return row;
    }

    private LinearLayout rowShell() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(64));
        row.setPadding(dp(20), dp(12), dp(20), dp(12));
        row.setBackgroundColor(bgColor);
        return row;
    }

    private TextView chevron() {
        TextView view = text("\u203A", 24, mutedColor, false);
        view.setGravity(Gravity.CENTER);
        return view;
    }

    private void paintSwitch(GradientDrawable track, View thumb, boolean on) {
        track.setColor(on ? accentColor
                : (night ? Color.parseColor("#5F6368") : Color.parseColor("#BDC1C6")));
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) thumb.getLayoutParams();
        params.gravity = on
                ? (Gravity.CENTER_VERTICAL | Gravity.END)
                : (Gravity.CENTER_VERTICAL | Gravity.START);
        params.leftMargin = dp(4);
        params.rightMargin = on ? dp(4) : 0;
        thumb.setLayoutParams(params);
    }

    private void describe(View row, String title, boolean on) {
        row.setContentDescription(title + ", " + (on ? "On" : "Off"));
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        view.setTextColor(color);
        if (bold) {
            view.setTypeface(view.getTypeface(), Typeface.BOLD);
        }
        return view;
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        boolean nowNight = (newConfig.uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        if (nowNight != night) {
            recreate();
        }
    }
}
