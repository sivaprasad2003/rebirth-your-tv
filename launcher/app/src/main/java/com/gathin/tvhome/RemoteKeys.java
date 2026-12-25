package com.gathin.tvhome;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.tv.TvContract;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

/**
 * Remote buttons that only the stock launcher answered, for InputKeyService, HomeKeyService, and
 * MainActivity: app_keys (config.xml or a theme) maps a keycode to the app it opens, as
 * "190:com.google.android.youtube.tv" or "KEYCODE_BUTTON_3:com.google.android.youtube.tv", or a scancode
 * as "scan:490:com.wbd.hbomax". A "hold:" prefix makes an entry the long-press action instead.
 */
final class RemoteKeys {

    /** How long a button is held before its "hold:" entry wins (Android's long-press timeout). */
    static final long HOLD_MS = 500;
    private static final String YOUTUBE_TV_PKG = "com.google.android.youtube.tv";
    private static final String[] YOUTUBE_FALLBACKS = {
            "com.google.android.youtube",
            "com.liskovsoft.smarttubetv.beta",
            "com.teamsmart.videomanager.tv",
            "com.liskovsoft.smarttubetv"
    };

    private RemoteKeys() { }

    /** keycode -> package, with key names resolved by Android. */
    static Map<Integer, String> parseAppKeys(String[] entries) {
        return parseAppKeys(Arrays.asList(entries), KeyEvent::keyCodeFromString);
    }

    static Map<Integer, String> parseAppKeys(Iterable<String> entries) {
        return parseAppKeys(entries, KeyEvent::keyCodeFromString);
    }

    static Map<Integer, String> parseAppKeys(Iterable<String> entries, ToIntFunction<String> names) {
        Map<Integer, String> keys = new HashMap<>();
        for (String entry : entries) {
            if (entry == null) continue;
            String[] parts = entry.split(":", 2);
            if (parts.length != 2 || parts[1].trim().isEmpty()) continue;
            String key = parts[0].trim();
            int code;
            if (key.matches("[0-9]{1,6}")) {
                code = Integer.parseInt(key);
            } else if (key.matches("KEYCODE_[A-Z0-9_]+")) {
                code = names.applyAsInt(key);
            } else {
                continue;
            }
            if (code > 0) keys.put(code, parts[1].trim());
        }
        return keys;
    }

    /** keycode -> package from the "hold:" entries; the rest of each entry reads as it does in parseAppKeys. */
    static Map<Integer, String> parseHoldAppKeys(String[] entries) {
        return parseHoldAppKeys(Arrays.asList(entries), KeyEvent::keyCodeFromString);
    }

    static Map<Integer, String> parseHoldAppKeys(Iterable<String> entries) {
        return parseHoldAppKeys(entries, KeyEvent::keyCodeFromString);
    }

    static Map<Integer, String> parseHoldAppKeys(Iterable<String> entries, ToIntFunction<String> names) {
        return parseAppKeys(holdEntries(entries), names);
    }

    /**
     * Applies key_filter dynamically so turning it on or off takes effect without restarting the service.
     * Note: when false, removes FLAG_REQUEST_FILTER_KEY_EVENTS so Volume/DPAD repeat is unaffected on
     * firmware where AccessibilityInputFilter drops held repeats.
     */
    static void applyKeyFilter(AccessibilityService service, boolean keyFilter) {
        AccessibilityServiceInfo info = service.getServiceInfo();
        if (info == null) return;
        int targetFlags = keyFilter
                ? (info.flags | AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS)
                : (info.flags & ~AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS);
        if (targetFlags == info.flags) return;
        info.flags = targetFlags;
        service.setServiceInfo(info);
    }

    /** scancode -> package from "scan:490:com.wbd.hbomax" entries. */
    static Map<Integer, String> parseAppScancodes(Iterable<String> entries) {
        Map<Integer, String> keys = new HashMap<>();
        for (String entry : entries) {
            if (entry == null) continue;
            String[] parts = entry.split(":", 3);
            if (parts.length != 3 || !parts[0].trim().equals("scan") || parts[2].trim().isEmpty()) continue;
            String code = parts[1].trim();
            if (!code.matches("[0-9]{1,6}")) continue;
            int scan = Integer.parseInt(code);
            if (scan > 0) keys.put(scan, parts[2].trim());
        }
        return keys;
    }

    /** scancode -> package from "hold:scan:..." entries. */
    static Map<Integer, String> parseHoldAppScancodes(Iterable<String> entries) {
        return parseAppScancodes(holdEntries(entries));
    }

    private static Iterable<String> holdEntries(Iterable<String> entries) {
        List<String> holds = new ArrayList<>();
        for (String entry : entries) {
            if (entry == null) continue;
            String text = entry.trim();
            if (text.startsWith("hold:")) holds.add(text.substring(5).trim());
        }
        return holds;
    }

    /** Handles recent apps trigger shortcuts (PatchWall=0, LiveTV=2, Menu=3, Guide=4) without SharedPrefs I/O. */
    static boolean handleRecentTrigger(Context ctx, KeyEvent event, int recentTrigger) {
        int code = event.getKeyCode();
        if (recentTrigger == 0 && (code == 192 || code == KeyEvent.KEYCODE_BUTTON_5)) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                openRecents(ctx);
            }
            return true;
        }
        if ((recentTrigger == 2 && (code == KeyEvent.KEYCODE_TV || code == 170))
                || (recentTrigger == 3 && code == KeyEvent.KEYCODE_MENU)
                || (recentTrigger == 4 && code == KeyEvent.KEYCODE_GUIDE)) {
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                openRecents(ctx);
            }
            return true;
        }
        return false;
    }

    static void openRecents(Context ctx) {
        try {
            ctx.startActivity(new Intent(ctx, RecentsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
        } catch (Exception ignored) {
        }
    }

    /**
     * Consumes a key mapped by either list. On release it opens the hold app after HOLD_MS, otherwise the normal
     * one; false means neither list has this key, so the caller can pass it on untouched (preserving auto-repeat).
     */
    static boolean handle(Context ctx, KeyEvent event, String app, String holdApp) {
        if (app == null && holdApp == null) return false;
        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
            launch(ctx, target(app, holdApp, event.getEventTime() - event.getDownTime()));
        }
        return true;
    }

    /** The app a mapped key opens: its hold entry after HOLD_MS, otherwise its normal one. */
    static String target(String app, String holdApp, long heldMs) {
        return heldMs >= HOLD_MS && holdApp != null ? holdApp : app;
    }

    /** The TV input id of an "input:<id>" target, e.g. "input:com.tcl.tvinput/.passthroughinput.TvPassThroughService/HW1413743104"; null for a package. */
    static String inputId(String target) {
        if (target == null || !target.startsWith("input:")) return null;
        String id = target.substring("input:".length()).trim();
        return id.isEmpty() ? null : id;
    }

    static Intent launchIntentForPackage(PackageManager pm, String pkg) {
        Intent open = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (open == null) open = pm.getLaunchIntentForPackage(pkg);
        return open;
    }

    /** Opens an app or TV input from a remote button, falling back across YouTube TV variants when absent. */
    static void launch(Context ctx, String pkg) {
        if (pkg == null || pkg.isEmpty()) return;
        String inputId = inputId(pkg);
        if (inputId != null) {
            Intent view = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(TvContract.buildChannelUriForPassthroughInput(inputId),
                            "vnd.android.cursor.item/channel")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                ctx.startActivity(view);
            } catch (ActivityNotFoundException | SecurityException ignored) {
            }
            return;
        }
        PackageManager pm = ctx.getPackageManager();
        String resolvedPkg = pkg;
        Intent open = launchIntentForPackage(pm, pkg);
        if (open == null && YOUTUBE_TV_PKG.equals(pkg)) {
            for (String candidate : YOUTUBE_FALLBACKS) {
                open = launchIntentForPackage(pm, candidate);
                if (open != null) {
                    resolvedPkg = candidate;
                    break;
                }
            }
        }
        if (open == null) return;
        try {
            ctx.startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
            RecentApps.record(ctx, resolvedPkg);
        } catch (ActivityNotFoundException | SecurityException ignored) {
        }
    }
}
