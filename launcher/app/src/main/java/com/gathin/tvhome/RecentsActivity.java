package com.gathin.tvhome;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Task switcher and memory cleaner: displays recent applications in Leanback glass cards,
 * loading entries and executing kills off the main thread for snappy TV navigation.
 */
public final class RecentsActivity extends Activity {

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final List<RecentApps.Entry> currentEntries = new ArrayList<>();
    private TextView ramStats;
    private final Runnable refreshRamRunnable = this::updateRamStats;
    private LinearLayout container;
    private View emptyText;
    private View btnClearAll;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_recents);

        View scrim = findViewById(R.id.recentsScrim);
        scrim.setOnClickListener(v -> finish());
        int panelOpacity = getSharedPreferences(Config.SETTINGS_NAME, MODE_PRIVATE).getInt("panel_opacity", 75);
        scrim.setBackgroundColor(LauncherSettingsActivity.getScrimColor(panelOpacity));
        ramStats = findViewById(R.id.recentsRamStats);
        container = findViewById(R.id.recentsContainer);
        emptyText = findViewById(R.id.emptyRecentsText);
        btnClearAll = findViewById(R.id.btnClearAll);
        boolean touchControls = getResources().getBoolean(R.bool.touch_controls);
        View btnClose = findViewById(R.id.btnCloseRecents);
        if (btnClose != null) {
            btnClose.setVisibility(touchControls ? View.VISIBLE : View.GONE);
            btnClose.setOnClickListener(v -> finish());
        }
        TextView hint = findViewById(R.id.recentsHint);
        if (hint != null && touchControls) {
            hint.setText(R.string.touch_recents_hint);
        }

        btnClearAll.setOnClickListener(v -> {
            List<RecentApps.Entry> snapshot = new ArrayList<>(currentEntries);
            currentEntries.clear();
            container.removeAllViews();
            emptyText.setVisibility(View.VISIBLE);
            btnClearAll.setVisibility(View.GONE);
            executor.execute(() -> {
                RecentApps.killAll(getApplicationContext(), snapshot);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    updateRamStats();
                    if (ramStats != null) {
                        ramStats.postDelayed(refreshRamRunnable, 400);
                        ramStats.postDelayed(refreshRamRunnable, 1000);
                    }
                    Toast.makeText(this, R.string.all_tasks_killed, Toast.LENGTH_SHORT).show();
                });
            });
        });

        updateRamStats();
        loadRecentsAsync();
    }

    private void updateRamStats() {
        if (isFinishing() || isDestroyed() || ramStats == null) return;
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) {
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            long availMb = mi.availMem / (1024 * 1024);
            long totalMb = mi.totalMem / (1024 * 1024);
            ramStats.setText(getString(R.string.ram_status, availMb, totalMb));
        }
    }

    private void loadRecentsAsync() {
        final Context appCtx = getApplicationContext();
        executor.execute(() -> {
            List<RecentApps.Entry> entries = RecentApps.getRecentEntries(appCtx);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                renderRecents(entries);
            });
        });
    }

    private void renderRecents(List<RecentApps.Entry> entries) {
        currentEntries.clear();
        currentEntries.addAll(entries);
        container.removeAllViews();
        if (entries.isEmpty()) {
            emptyText.setVisibility(View.VISIBLE);
            if (btnClearAll != null) btnClearAll.setVisibility(View.GONE);
            return;
        }
        emptyText.setVisibility(View.GONE);
        if (btnClearAll != null) btnClearAll.setVisibility(View.VISIBLE);

        for (RecentApps.Entry entry : entries) {
            View card = getLayoutInflater().inflate(R.layout.item_recent_app, container, false);
            ((ImageView) card.findViewById(R.id.appIcon)).setImageDrawable(entry.icon);
            ((TextView) card.findViewById(R.id.appLabel)).setText(entry.label);
            TextView appStatus = card.findViewById(R.id.appStatus);
            if (appStatus != null) {
                if (entry.ramMb > 0) {
                    appStatus.setText(entry.ramMb + " MB");
                    appStatus.setVisibility(View.VISIBLE);
                } else {
                    appStatus.setVisibility(View.GONE);
                }
            }

            card.setOnClickListener(v -> {
                Intent launch = RemoteKeys.launchIntentForPackage(getPackageManager(), entry.packageName);
                if (launch != null) {
                    finish();
                    try {
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                        startActivity(launch);
                    } catch (Exception e) {
                        Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
                    }
                }
            });

            card.setOnKeyListener((v, keyCode, event) -> {
                if (event.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                    killCard(card, entry);
                    return true;
                }
                return false;
            });

            container.addView(card);
        }

        if (container.getChildCount() > 0) {
            container.getChildAt(0).requestFocus();
        }
    }

    private void killCard(View card, RecentApps.Entry entry) {
        currentEntries.remove(entry);
        final Context appCtx = getApplicationContext();
        executor.execute(() -> RecentApps.kill(appCtx, entry.packageName));
        card.animate().alpha(0f).translationY(-40f).setDuration(180).withEndAction(() -> {
            if (isFinishing() || isDestroyed()) return;
            container.removeView(card);
            if (container.getChildCount() == 0) {
                emptyText.setVisibility(View.VISIBLE);
                if (btnClearAll != null) btnClearAll.setVisibility(View.GONE);
            } else {
                container.getChildAt(0).requestFocus();
            }
            updateRamStats();
            if (ramStats != null) {
                ramStats.postDelayed(refreshRamRunnable, 400);
                ramStats.postDelayed(refreshRamRunnable, 1000);
            }
        }).start();
        Toast.makeText(this, getString(R.string.task_killed, entry.label), Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onPause() {
        super.onPause();
        finish();
        overridePendingTransition(0, 0);
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        if (ramStats != null) ramStats.removeCallbacks(refreshRamRunnable);
        super.onDestroy();
    }
}
