package com.gathin.tvhome;

import android.Manifest;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Restores the launcher's accessibility key helpers (HomeKeyService & InputKeyService) and default
 * ClockDream screensaver natively after fresh installs, Clear Data, reboots, or force-stops, provided
 * WRITE_SECURE_SETTINGS is granted. Explicit user opt-outs (unbinding via System Settings) are respected.
 */
final class ServiceRepair {
    private static final String PREFS = "accessibility_helpers";
    private static final String OPT_OUT_PREFIX = "opt_out_";
    private static final String FIRST_RUN_DEFAULTS = "first_run_system_defaults";
    private static final Class<?>[] DEFAULT_SERVICES = {HomeKeyService.class, InputKeyService.class};

    private ServiceRepair() {
    }

    static boolean canWriteSecureSettings(Context context) {
        return context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS)
                == PackageManager.PERMISSION_GRANTED;
    }

    static void connected(Context context, Class<?> service) {
        prefs(context).edit()
                .putBoolean(service.getName(), true)
                .remove(OPT_OUT_PREFIX + service.getName())
                .apply();
    }

    static void disconnected(Context context, Class<?> service) {
        prefs(context).edit()
                .remove(service.getName())
                .putBoolean(OPT_OUT_PREFIX + service.getName(), true)
                .apply();
    }

    static boolean isAnyServiceEnabled(Context context) {
        try {
            ContentResolver cr = context.getContentResolver();
            if (Settings.Secure.getInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0) != 1) {
                return false;
            }
            String list = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (list == null || list.isEmpty() || "null".equals(list)) return false;
            String pkg = context.getPackageName();
            for (String entry : list.split(":")) {
                ComponentName name = ComponentName.unflattenFromString(entry.trim());
                if (name != null && pkg.equals(name.getPackageName())) {
                    String cls = name.getClassName();
                    if (HomeKeyService.class.getName().equals(cls)
                            || InputKeyService.class.getName().equals(cls)) {
                        return true;
                    }
                }
            }
        } catch (RuntimeException ignored) {
        }
        return false;
    }

    static boolean enableAllNow(Context context) {
        SharedPreferences.Editor editor = prefs(context).edit();
        for (Class<?> svc : DEFAULT_SERVICES) {
            editor.remove(OPT_OUT_PREFIX + svc.getName());
            editor.putBoolean(svc.getName(), true);
        }
        editor.apply();
        restore(context);
        return isAnyServiceEnabled(context);
    }

    static void restore(Context context) {
        if (!canWriteSecureSettings(context)) return;
        SharedPreferences p = prefs(context);
        try {
            ContentResolver cr = context.getContentResolver();
            if (!p.getBoolean(FIRST_RUN_DEFAULTS, false)) {
                p.edit().putBoolean(FIRST_RUN_DEFAULTS, true).apply();
                String currentDream = Settings.Secure.getString(cr, "screensaver_components");
                if (currentDream == null || currentDream.trim().isEmpty()
                        || "null".equals(currentDream.trim())
                        || currentDream.contains("com.google.android.apps.tv.dreamx")) {
                    Settings.Secure.putString(cr, "screensaver_components",
                            new ComponentName(context, ClockDream.class).flattenToShortString());
                    Settings.Secure.putInt(cr, "screensaver_enabled", 1);
                }
            }

            String list = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            List<ComponentName> enabled = new ArrayList<>();
            Set<ComponentName> seen = new LinkedHashSet<>();
            if (list != null && !"null".equals(list)) {
                for (String entry : list.split(":")) {
                    ComponentName name = ComponentName.unflattenFromString(entry.trim());
                    if (name != null && seen.add(name)) enabled.add(name);
                }
            }

            Set<String> targets = new LinkedHashSet<>();
            for (String key : p.getAll().keySet()) {
                if (!key.startsWith(OPT_OUT_PREFIX) && !FIRST_RUN_DEFAULTS.equals(key)
                        && Boolean.TRUE.equals(p.getAll().get(key))) {
                    targets.add(key);
                }
            }
            for (Class<?> svc : DEFAULT_SERVICES) {
                String cls = svc.getName();
                if (!p.getBoolean(OPT_OUT_PREFIX + cls, false)) {
                    targets.add(cls);
                }
            }

            boolean missing = false;
            for (String service : targets) {
                ComponentName name = new ComponentName(context.getPackageName(), service);
                if (seen.add(name)) {
                    enabled.add(name);
                    missing = true;
                }
            }

            boolean needEnable = !enabled.isEmpty()
                    && Settings.Secure.getInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0) != 1;
            if (!missing && !needEnable) return;

            if (missing) {
                StringBuilder updated = new StringBuilder();
                for (ComponentName name : enabled) {
                    if (updated.length() > 0) updated.append(':');
                    updated.append(name.flattenToShortString());
                }
                Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, updated.toString());
            }
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1);
        } catch (RuntimeException ignored) {
            // The setting is the system's; a refusal leaves the helper off without crashing.
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
