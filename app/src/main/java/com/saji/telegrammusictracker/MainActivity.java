package com.saji.telegrammusictracker;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;

import java.util.List;

public class MainActivity extends Activity {
    private static final int BG = Color.parseColor("#191e34");
    private static final int ROW_A = Color.parseColor("#293450");
    private static final int ROW_B = Color.parseColor("#1d2538");
    private static final int TEXT = Color.parseColor("#dc9750");

    private static final String PREFS = "settings";
    private static final String KEY_FONT_SIZE = "font_size_sp";

    private static final String FILTER_WEEK = "WEEK";
    private static final String FILTER_MONTH = "MONTH";
    private static final String FILTER_YEAR = "YEAR";
    private static final String FILTER_ALL = "ALL";

    private MusicDb db;
    private TableLayout tableLayout;
    private TextView emptyView;

    private String activeFilter = FILTER_ALL;
    private float fontSizeSp = 14f;

    private Button weekButton;
    private Button monthButton;
    private Button yearButton;
    private Button allButton;

    private boolean permissionDialogShown = false;

    private final Handler refreshHandler = new Handler(Looper.getMainLooper());

    private final Runnable autoRefresh = new Runnable() {
        @Override
        public void run() {
            refreshTable();
            refreshHandler.postDelayed(this, 10000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(savedInstanceState);

        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        fontSizeSp = prefs.getFloat(KEY_FONT_SIZE, 14f);

        if (fontSizeSp > 16f) {
            fontSizeSp = 16f;
            prefs.edit().putFloat(KEY_FONT_SIZE, fontSizeSp).apply();
        }
        
        
        db = new MusicDb(this);
        
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(
                dp(16),
                getStatusBarHeight() + dp(16),
                dp(16),
                getNavigationBarHeight() + dp(16)
        );

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout filterRow = new LinearLayout(this);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        filterRow.setGravity(Gravity.CENTER_VERTICAL);

        weekButton = makeFilterButton("Last Week", FILTER_WEEK);
        monthButton = makeFilterButton("Last Month", FILTER_MONTH);
        yearButton = makeFilterButton("Last Year", FILTER_YEAR);
        allButton = makeFilterButton("All Time", FILTER_ALL);

        filterRow.addView(weekButton);
        filterRow.addView(monthButton);
        filterRow.addView(yearButton);
        filterRow.addView(allButton);

        topRow.addView(filterRow, new LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
        ));

        Button gearButton = makeGearButton();
        gearButton.setOnClickListener(v -> showFontSizeDialog());
        topRow.addView(gearButton);

        root.addView(topRow);
        root.addView(space(dp(14)));

        ScrollView verticalScrollView = new ScrollView(this);
        verticalScrollView.setFillViewport(true);
        verticalScrollView.setBackgroundColor(BG);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackgroundColor(BG);

        tableLayout = new TableLayout(this);
        tableLayout.setStretchAllColumns(false);

        emptyView = new TextView(this);
        emptyView.setTextColor(TEXT);
        emptyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp + 2);
        emptyView.setText("No history yet. Play some songs in Telegram.");
        emptyView.setPadding(0, dp(24), 0, dp(24));

        content.addView(tableLayout);
        content.addView(emptyView);

        verticalScrollView.addView(content);

        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0
        );
        scrollParams.weight = 1;
        root.addView(verticalScrollView, scrollParams);

        Button clearHistoryButton = makeActionButton("Clear History");
        clearHistoryButton.setOnClickListener(v -> confirmClearHistory());
        root.addView(clearHistoryButton);

        setContentView(root);

        updateFilterButtons();
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (!hasNotificationAccess()) {
            if (!permissionDialogShown) {
                permissionDialogShown = true;
                askForNotificationAccess();
            }
        } else {
            permissionDialogShown = false;
        }

        refreshTable();
        refreshHandler.removeCallbacks(autoRefresh);
        refreshHandler.postDelayed(autoRefresh, 10000);
    }

    @Override
    protected void onPause() {
        refreshHandler.removeCallbacks(autoRefresh);
        super.onPause();
    }

    private void askForNotificationAccess() {
        new AlertDialog.Builder(this)
                .setTitle("Permission needed")
                .setMessage("Telegram Music Tracker needs Notification Access to read Telegram's media notification and track played songs.")
                .setPositiveButton("Open settings", (dialog, which) ->
                        startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                )
                .setNegativeButton("Not now", null)
                .show();
    }

    private boolean hasNotificationAccess() {
        String enabled = Settings.Secure.getString(
                getContentResolver(),
                "enabled_notification_listeners"
        );

        if (enabled == null) {
            return false;
        }

        ComponentName component = new ComponentName(this, TelegramMusicListenerService.class);
        String flat = component.flattenToString();
        String shortFlat = component.flattenToShortString();

        return enabled.contains(flat) || enabled.contains(shortFlat);
    }

    private Button makeFilterButton(String text, String filterKey) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, Math.max(11f, fontSizeSp - 2));
        button.setPadding(dp(8), dp(6), dp(8), dp(6));
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setOnClickListener(v -> {
            activeFilter = filterKey;
            updateFilterButtons();
            refreshTable();
        });

        button.setSingleLine(true);
        button.setEllipsize(TextUtils.TruncateAt.END);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0,
                filterButtonHeight(),
                1f
        );
        lp.rightMargin = dp(6);
        button.setLayoutParams(lp);

        return button;
    }

    private void updateFilterButtons() {
        styleFilterButton(weekButton, FILTER_WEEK.equals(activeFilter));
        styleFilterButton(monthButton, FILTER_MONTH.equals(activeFilter));
        styleFilterButton(yearButton, FILTER_YEAR.equals(activeFilter));
        styleFilterButton(allButton, FILTER_ALL.equals(activeFilter));
    }

    private void styleFilterButton(Button button, boolean selected) {
        if (button == null) {
            return;
        }

        button.setTextColor(TEXT);

        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(selected ? ROW_A : ROW_B);
        drawable.setCornerRadius(dp(20));
        if (selected) {
            drawable.setStroke(dp(1), TEXT);
        }

        button.setBackground(drawable);
    }

    private Button makeGearButton() {
        Button button = new Button(this);
        button.setText("⚙");
        button.setTextColor(TEXT);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        button.setAllCaps(false);
        button.setBackground(makeRoundedDrawable(ROW_A));
        button.setPadding(0, 0, 0, 0);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(44), dp(42));
        button.setLayoutParams(lp);

        return button;
    }

    private void refreshTable() {
        tableLayout.removeAllViews();

        List<MusicDb.TopTrack> tracks = db.getTopTracks(activeFilter);

        if (tracks.isEmpty()) {
            emptyView.setVisibility(View.VISIBLE);
            return;
        }

        emptyView.setVisibility(View.GONE);

        addHeaderRow();

        for (int i = 0; i < tracks.size(); i++) {
            addTrackRow(tracks.get(i), i);
        }
    }

    private int tableWidth() {
        return getResources().getDisplayMetrics().widthPixels - dp(32);
    }

    private int rankWidth() {
        return dp(36);
    }

    private int playWidth() {
        return dp(52);
    }

    private int titleWidth() {
        int remaining = tableWidth() - rankWidth() - playWidth();
        return (int) (remaining * 0.36f);
    }

    private int artistWidth() {
        int remaining = tableWidth() - rankWidth() - playWidth();
        return (int) (remaining * 0.29f);
    }

    private int albumWidth() {
        int remaining = tableWidth() - rankWidth() - playWidth();
        return remaining - titleWidth() - artistWidth();
    }

    private void addHeaderRow() {
        TableRow row = new TableRow(this);
        row.setBackground(makeRoundedDrawable(ROW_A));
        row.setPadding(dp(6), dp(4), dp(6), dp(4));
        row.setMinimumHeight(headerRowHeight());

        row.addView(makeCell("#", true, Gravity.CENTER, rankWidth(), false));
        row.addView(makeCell("Title", true, Gravity.START, titleWidth(), false));
        row.addView(makeCell("Artist", true, Gravity.START, artistWidth(), false));
        row.addView(makeCell("Album", true, Gravity.START, albumWidth(), false));
        row.addView(makeCell("Play", true, Gravity.CENTER, playWidth(), false));

        TableLayout.LayoutParams params = new TableLayout.LayoutParams(
                TableLayout.LayoutParams.MATCH_PARENT,
                headerRowHeight()
        );
        params.bottomMargin = dp(8);

        tableLayout.addView(row, params);
    }

    private void addTrackRow(MusicDb.TopTrack track, int index) {
        TableRow row = new TableRow(this);
        row.setBackground(makeRoundedDrawable(index % 2 == 0 ? ROW_B : ROW_A));
        row.setPadding(dp(6), dp(4), dp(6), dp(4));
        row.setMinimumHeight(dataRowHeight());

        row.addView(makeCell(String.valueOf(track.rank) + ".", false, Gravity.CENTER, rankWidth(), false));
        row.addView(makeCell(nullSafe(track.title, "(unknown title)"), false, Gravity.START, titleWidth(), true));
        row.addView(makeCell(nullSafe(track.artist, "(unknown artist)"), false, Gravity.START, artistWidth(), true));
        row.addView(makeCell(nullSafe(track.album, ""), false, Gravity.START, albumWidth(), true));
        row.addView(makeCell(String.valueOf(track.listenCount), false, Gravity.CENTER, playWidth(), false));

        TableLayout.LayoutParams params = new TableLayout.LayoutParams(
                TableLayout.LayoutParams.MATCH_PARENT,
                dataRowHeight()
        );
        params.bottomMargin = dp(8);

        tableLayout.addView(row, params);
    }

    private TextView makeCell(
            String text,
            boolean bold,
            int gravity,
            int widthPx,
            boolean delayedMarquee
    ) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(TEXT);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, bold ? fontSizeSp : fontSizeSp);
        tv.setPadding(dp(4), 0, dp(4), 0);
        tv.setGravity(gravity | Gravity.CENTER_VERTICAL);
        tv.setMaxLines(2);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setIncludeFontPadding(false);

        if (bold) {
            tv.setTypeface(Typeface.DEFAULT_BOLD);
        }

        TableRow.LayoutParams lp = new TableRow.LayoutParams(
                widthPx,
                TableRow.LayoutParams.MATCH_PARENT
        );
        tv.setLayoutParams(lp);

        if (delayedMarquee) {
            enableDelayedMarqueeIfNeeded(tv);
        }

        return tv;
    }

    private void enableDelayedMarqueeIfNeeded(TextView tv) {
        tv.post(() -> {
            boolean needsMarquee = false;

            if (tv.getLayout() != null) {
                for (int i = 0; i < tv.getLineCount(); i++) {
                    if (tv.getLayout().getEllipsisCount(i) > 0) {
                        needsMarquee = true;
                        break;
                    }
                }
            }

            if (!needsMarquee) {
                return;
            }

            tv.postDelayed(() -> {
                tv.setSingleLine(true);
                tv.setMaxLines(1);
                tv.setHorizontallyScrolling(true);
                tv.setEllipsize(TextUtils.TruncateAt.MARQUEE);
                tv.setMarqueeRepeatLimit(-1);
                tv.setSelected(true);
                tv.setFocusable(true);
                tv.setFocusableInTouchMode(true);
            }, 3000);
        });
    }

    private Button makeActionButton(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextColor(TEXT);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp);
        button.setAllCaps(false);
        button.setBackground(makeRoundedDrawable(ROW_A));
        button.setPadding(dp(12), dp(12), dp(12), dp(12));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(64)
        );
        lp.topMargin = dp(16);
        button.setLayoutParams(lp);

        return button;
    }

    private void showFontSizeDialog() {
        String[] labels = {"Small", "Medium", "Large"};
        float[] values = {12f, 14f, 16f};

        int checked = 1;
        for (int i = 0; i < values.length; i++) {
            if (values[i] == fontSizeSp) {
                checked = i;
                break;
            }
        }

        new AlertDialog.Builder(this)
                .setTitle("Font size")
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    fontSizeSp = values[which];
                    getSharedPreferences(PREFS, MODE_PRIVATE)
                            .edit()
                            .putFloat(KEY_FONT_SIZE, fontSizeSp)
                            .apply();
                    dialog.dismiss();
                    recreate();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmClearHistory() {
        new AlertDialog.Builder(this)
                .setTitle("Clear history")
                .setMessage("Are you sure you want to clear all music history? This action cannot be undone.")
                .setPositiveButton("Clear", (dialog, which) -> {
                    db.clearHistory();
                    refreshTable();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private GradientDrawable makeRoundedDrawable(int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(14));
        return drawable;
    }

    private View space(int heightPx) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                heightPx
        ));
        return v;
    }

    private int getStatusBarHeight() {
        int resourceId = getResources().getIdentifier(
                "status_bar_height",
                "dimen",
                "android"
        );

        if (resourceId > 0) {
            return getResources().getDimensionPixelSize(resourceId);
        }

        return dp(24);
    }

    private int getNavigationBarHeight() {
        int resourceId = getResources().getIdentifier(
                "navigation_bar_height",
                "dimen",
                "android"
        );

        if (resourceId > 0) {
            return getResources().getDimensionPixelSize(resourceId);
        }

        return dp(16);
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                value,
                getResources().getDisplayMetrics()
        ));
    }

    private String nullSafe(String value, String fallback) {
        return TextUtils.isEmpty(value) ? fallback : value;
    }
    
    private int headerRowHeight() {
        return dp(Math.round(fontSizeSp * 2.4f + 14));
    }

    private int dataRowHeight() {
        return dp(Math.round(fontSizeSp * 3.6f + 14));
    }

    private int filterButtonHeight() {
        return dp(Math.round(fontSizeSp * 2.4f + 12));
    }
}
