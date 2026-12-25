package com.gathin.tvhome;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.UserManager;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Toast;

import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Sends the remote's Home button to this launcher on remotes that emit KEYCODE_ALL_APPS for Home
 * (Xiaomi sticks and boxes) and routes Settings / Recent apps / app_keys globally. Every other key
 * passes through untouched immediately so Volume/DPAD key auto-repeat is preserved.
 */
public class HomeKeyService extends AccessibilityService {

    /** restore_key_services was on when the config was read: this helper is noted for ServiceRepair. */
    private boolean repairRecord;
    /** Remote buttons that should open Settings (config.xml, settings_key_scancodes and settings_key_keycodes). */
    private int[] settingsScancodes = new int[0];
    private int[] settingsKeycodes = new int[0];
    private long homeKeyDownTime = 0;
    private boolean homeLongPressTriggered = false;
    private boolean settingsPanel;
    private int recentTrigger;
    /** app_keys, the same maps InputKeyService reads, for setups that run only this service. */
    private Map<Integer, String> appKeys = Collections.emptyMap();
    private Map<Integer, String> appScancodes = Collections.emptyMap();
    private Map<Integer, String> holdAppKeys = Collections.emptyMap();
    private Map<Integer, String> holdAppScancodes = Collections.emptyMap();

    /** Waits for the user to unlock when Android binds this service at boot; null once the config is read. */
    private BroadcastReceiver unlockReceiver;
    private SharedPreferences prefs;
    private SharedPreferences.OnSharedPreferenceChangeListener prefsListener;
    /** The stock launcher's HOME activities (stock_home_redirect), disabled ones included. */
    private final Set<String> stockHome = new HashSet<>();
    private String lastRecordedPkg;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        settingsScancodes = getResources().getIntArray(R.array.settings_key_scancodes);
        UserManager users = getSystemService(UserManager.class);
        if (users != null && users.isUserUnlocked()) {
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
        if (users != null && users.isUserUnlocked()) {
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
        settingsKeycodes = config.settingsKeycodes;
        settingsPanel = config.settingsKeyPanel;
        recentTrigger = config.recentAppsTrigger;
        appKeys = RemoteKeys.parseAppKeys(config.appKeys);
        appScancodes = RemoteKeys.parseAppScancodes(config.appKeys);
        holdAppKeys = RemoteKeys.parseHoldAppKeys(config.appKeys);
        holdAppScancodes = RemoteKeys.parseHoldAppScancodes(config.appKeys);
        RemoteKeys.applyKeyFilter(this, config.keyFilter);
        stockHome.clear();
        if (!config.stockHomeRedirect.isEmpty()) {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(config.stockHomeRedirect);
            for (ResolveInfo ri : getPackageManager().queryIntentActivities(home, PackageManager.MATCH_DISABLED_COMPONENTS)) {
                stockHome.add(ri.activityInfo.name);
            }
        }
        AccessibilityServiceInfo info = getServiceInfo();
        if (info != null && (info.eventTypes & AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) == 0) {
            info.eventTypes |= AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
            setServiceInfo(info);
        }
    }

    private boolean isSettingsKey(KeyEvent event) {
        int code = event.getKeyCode();
        if (code == KeyEvent.KEYCODE_SETTINGS) return true;
        int scan = event.getScanCode();
        for (int sc : settingsScancodes) if (scan == sc) return true;
        for (int kc : settingsKeycodes) if (code == kc) return true;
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
        if (isSettingsKey(event)) {
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                Intent open = settingsPanel ? new Intent(this, QuickSettingsActivity.class)
                        : SystemSettings.intent(this, Settings.ACTION_SETTINGS);
                try {
                    startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (ActivityNotFoundException | SecurityException unavailable) {
                    Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
                }
            }
            return true;
        }
        if (RemoteKeys.handleRecentTrigger(this, event, recentTrigger)) return true;
        if (RemoteKeys.handle(this, event, appKeys.get(code), holdAppKeys.get(code))) return true;
        if (code == KeyEvent.KEYCODE_ALL_APPS || code == KeyEvent.KEYCODE_HOME) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() == 0) {
                    homeKeyDownTime = android.os.SystemClock.uptimeMillis();
                    homeLongPressTriggered = false;
                } else if (event.getRepeatCount() > 0 && !homeLongPressTriggered) {
                    if (recentTrigger == 1 && android.os.SystemClock.uptimeMillis() - homeKeyDownTime >= RemoteKeys.HOLD_MS) {
                        homeLongPressTriggered = true;
                        RemoteKeys.openRecents(this);
                        return true;
                    }
                }
            } else if (event.getAction() == KeyEvent.ACTION_UP) {
                if (homeLongPressTriggered) {
                    homeLongPressTriggered = false;
                    return true;
                }
                homeKeyDownTime = 0;
                if (code == KeyEvent.KEYCODE_ALL_APPS && !event.isCanceled()) {
                    Intent home = new Intent(Intent.ACTION_MAIN)
                            .addCategory(Intent.CATEGORY_HOME)
                            .setPackage(getPackageName())
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                    startActivity(home);
                    return true;
                }
            }
            if (code == KeyEvent.KEYCODE_ALL_APPS) return true;
        }
        return false;
    }

    /** Unbound by Android: the user turned the helper off, so Home doesn't put it back (ServiceRepair). */
    @Override
    public boolean onUnbind(Intent intent) {
        if (repairRecord) ServiceRepair.disconnected(this, getClass());
        return super.onUnbind(intent);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence pkgName = event.getPackageName();
        if (pkgName != null) {
            String pkg = pkgName.toString();
            if (!pkg.equals(getPackageName()) && !pkg.equals(lastRecordedPkg) && !RecentApps.isExcluded(pkg)) {
                lastRecordedPkg = pkg;
                RecentApps.record(this, pkg);
            }
        }
        if (stockHome.isEmpty()) return;
        CharSequence cls = event.getClassName();
        if (cls != null && stockHome.contains(cls.toString())) {
            startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(getPackageName())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
        }
    }

    @Override
    public void onInterrupt() {
    }
}
