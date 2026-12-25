package com.gathin.tvhome;

import android.accessibilityservice.AccessibilityService;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.UserManager;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

import java.util.Collections;
import java.util.Map;

/**
 * Maps the remote's Input button to the system input switcher and app_keys (such as YouTube 190, Netflix 191,
 * Prime 195) globally across apps, while passing unmatched keys (Volume, DPAD) through untouched.
 */
public class InputKeyService extends AccessibilityService {

    private static final String ACTION_VIEW_INPUTS = "com.android.tv.action.VIEW_INPUTS";

    private int[] inputKeycodes = new int[0];
    private Map<Integer, String> appKeys = Collections.emptyMap();
    private Map<Integer, String> appScancodes = Collections.emptyMap();
    private Map<Integer, String> holdAppKeys = Collections.emptyMap();
    private Map<Integer, String> holdAppScancodes = Collections.emptyMap();
    private boolean repairRecord;
    private int recentTrigger;

    private BroadcastReceiver unlockReceiver;
    private SharedPreferences prefs;
    private SharedPreferences.OnSharedPreferenceChangeListener prefsListener;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        UserManager users = getSystemService(UserManager.class);
        if (users == null || users.isUserUnlocked()) {
            onUserUnlocked();
            return;
        }
        unlockReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                stopWaitingForUnlock();
                onUserUnlocked();
            }
        };
        registerReceiver(unlockReceiver, new IntentFilter(Intent.ACTION_USER_UNLOCKED));
        if (users.isUserUnlocked()) {
            stopWaitingForUnlock();
            onUserUnlocked();
        }
    }

    private void onUserUnlocked() {
        if (prefs == null) {
            prefs = getSharedPreferences(Config.SETTINGS_NAME, MODE_PRIVATE);
            prefsListener = (p, k) -> loadConfig();
            prefs.registerOnSharedPreferenceChangeListener(prefsListener);
        }
        loadConfig();
    }

    private void stopWaitingForUnlock() {
        if (unlockReceiver == null) return;
        try {
            unregisterReceiver(unlockReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        unlockReceiver = null;
    }

    @Override
    public void onDestroy() {
        stopWaitingForUnlock();
        if (prefs != null && prefsListener != null) {
            prefs.unregisterOnSharedPreferenceChangeListener(prefsListener);
            prefsListener = null;
        }
        super.onDestroy();
    }

    private void loadConfig() {
        Config config = Config.load(this);
        repairRecord = config.restoreKeyServices;
        if (repairRecord) ServiceRepair.connected(this, getClass());
        recentTrigger = config.recentAppsTrigger;
        inputKeycodes = config.inputKeycodes;
        appKeys = RemoteKeys.parseAppKeys(config.appKeys);
        appScancodes = RemoteKeys.parseAppScancodes(config.appKeys);
        holdAppKeys = RemoteKeys.parseHoldAppKeys(config.appKeys);
        holdAppScancodes = RemoteKeys.parseHoldAppScancodes(config.appKeys);
        RemoteKeys.applyKeyFilter(this, config.keyFilter);
    }

    private boolean isInputKey(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_TV || keyCode == KeyEvent.KEYCODE_TV_INPUT) return true;
        for (int code : inputKeycodes) if (keyCode == code) return true;
        return false;
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        int scan = event.getScanCode();
        if (scan > 0 && (!appScancodes.isEmpty() || !holdAppScancodes.isEmpty())) {
            if (RemoteKeys.handle(this, event, appScancodes.get(scan), holdAppScancodes.get(scan))) {
                return true;
            }
        }
        int code = event.getKeyCode();
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN
                || code == KeyEvent.KEYCODE_VOLUME_MUTE) {
            return RemoteKeys.handle(this, event, appKeys.get(code), holdAppKeys.get(code));
        }
        if (RemoteKeys.handleRecentTrigger(this, event, recentTrigger)) return true;
        if (RemoteKeys.handle(this, event, appKeys.get(code), holdAppKeys.get(code))) return true;
        if (!isInputKey(code)) return false;
        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
            try {
                startActivity(new Intent(ACTION_VIEW_INPUTS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (ActivityNotFoundException ignored) {
            }
        }
        return true;
    }

    /** Unbound by Android: the user turned the helper off, so Home doesn't put it back (ServiceRepair). */
    @Override
    public boolean onUnbind(Intent intent) {
        if (repairRecord) ServiceRepair.disconnected(this, getClass());
        return super.onUnbind(intent);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }
}
