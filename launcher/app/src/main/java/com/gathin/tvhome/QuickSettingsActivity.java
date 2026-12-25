package com.gathin.tvhome;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * The panel the remote's Settings button opens when {@code settings_key_panel} is on (HomeKeyService):
 * a few glass rows under the Settings pill, over Home or whatever app is playing. Translucent and in a
 * task of its own, so the app behind keeps running and Back, outside taps, or moving the selector away
 * closes the panel. Pressing Settings again closes the panel.
 */
public final class QuickSettingsActivity extends Activity {

    private LinearLayout rows;
    private boolean dismissing;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_quick_settings);
        SharedPreferences prefs = getSharedPreferences(Config.SETTINGS_NAME, MODE_PRIVATE);
        View scrim = findViewById(R.id.scrim);
        scrim.setOnClickListener(v -> dismissPanel());
        // Keep the full-screen window transparent behind the floating panel so Home/video remains clear.
        scrim.setBackgroundColor(Color.TRANSPARENT);
        View panel = findViewById(R.id.panel);
        if (panel != null) {
            panel.setBackground(LauncherSettingsActivity.createGlassPanelDrawable(
                    getResources().getDisplayMetrics().density, prefs.getInt("panel_opacity", 75)));
        }
        rows = findViewById(R.id.rows);
        addRow(rows, R.drawable.ic_settings, R.string.tv_settings, 0, SystemSettings.intent(this, Settings.ACTION_SETTINGS));
        addRow(rows, R.drawable.ic_picture, R.string.quick_picture, 0, SystemSettings.intent(this, Settings.ACTION_DISPLAY_SETTINGS));
        addRow(rows, R.drawable.ic_sound, R.string.quick_sound, 0, SystemSettings.intent(this, Settings.ACTION_SOUND_SETTINGS));
        if (prefs.getBoolean("screen_blanker", false)) {
            addRow(rows, R.drawable.ic_picture, R.string.quick_screen_off, 0,
                    new Intent(this, BlankActivity.class));
        }
        addRow(rows, R.drawable.ic_apps, R.string.quick_apps, 0,
                SystemSettings.intent(this, Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS));
        addRow(rows, R.drawable.ic_apps, R.string.recent_apps_title, 0,
                new Intent(this, RecentsActivity.class));
        // Through Home, so it rebuilds with the new choices when Launcher settings closes.
        addRow(rows, R.drawable.ic_home_settings, R.string.launcher_settings, 0,
                new Intent(this, MainActivity.class).setAction(MainActivity.ACTION_LAUNCHER_SETTINGS));
        if (rows.getChildCount() > 0) rows.getChildAt(0).requestFocus();
    }

    private void dismissPanel() {
        if (dismissing) return;
        dismissing = true;
        finish();
        overridePendingTransition(0, 0);
    }

    @Override
    public void onBackPressed() {
        dismissPanel();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) return true;
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) dismissPanel();
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                dismissPanel();
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_UP && rows != null) {
                View focused = getCurrentFocus();
                int idx = focused != null ? rows.indexOfChild(focused) : -1;
                if (idx <= 0) {
                    dismissPanel();
                    return true;
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    /** Settings pressed again while the panel is up. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        dismissPanel();
    }

    /** Anything else taking the screen (Home, an app, a screensaver) closes the panel. */
    @Override
    protected void onPause() {
        super.onPause();
        finish();
        overridePendingTransition(0, 0);
    }

    private void addRow(LinearLayout rows, int icon, int title, int status, Intent target) {
        View row = getLayoutInflater().inflate(R.layout.item_input, rows, false);
        ((ImageView) row.findViewById(R.id.icon)).setImageResource(icon);
        ((TextView) row.findViewById(R.id.title)).setText(title);
        row.findViewById(R.id.dot).setVisibility(View.GONE);
        TextView hint = row.findViewById(R.id.status);
        if (status != 0) hint.setText(status);
        else hint.setVisibility(View.GONE);
        row.setOnClickListener(v -> {
            try {
                startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (ActivityNotFoundException | SecurityException e) {
                Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
            }
            dismissPanel();
        });
        rows.addView(row);
    }
}
