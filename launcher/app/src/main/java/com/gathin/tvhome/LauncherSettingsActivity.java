package com.gathin.tvhome;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Remote-friendly settings owned by the launcher; system settings stay one row away. */
public final class LauncherSettingsActivity extends Activity {
    static final String EXTRA_REORDER = "com.gathin.tvhome.extra.REORDER_FROM_SETTINGS";
    private static final int REQUEST_PICK_WALLPAPER = 44;
    private static final int REQUEST_WALLPAPER_PERMISSION = 45;
    private static final String TV_DOCUMENTS_STUB_PKG = "com.android.tv.frameworkpackagestubs";
    private static final int[] DOCK_OPACITIES = {100, 70, 50, 30};
    private static final int[] SCREENSAVER_TIMEOUTS = {0, 5, 10, 15, 30};

    private SharedPreferences choices;
    private AlertDialog activeDialog;
    private final ExecutorService wallpaperExecutor = Executors.newSingleThreadExecutor();

    private final TextView[] columnChoices = new TextView[4];
    private final TextView[] rowChoices = new TextView[4];
    private final TextView[] dockChoices = new TextView[DOCK_OPACITIES.length];
    private View settingsRoot;
    private TextView wallpaperChoice;
    private TextView animationsChoice;
    private TextView advancedChoice;
    private TextView ambientGlowChoice;
    private TextView dockGlassChoice;
    private TextView showStatsChoice;
    private TextView showBluetoothChoice;
    private TextView showInputsChoice;
    private TextView showNetworkChoice;
    private TextView wifiStatusColorChoice;
    private TextView iconOnlyButtonsChoice;
    private TextView cinematicChoice;
    private TextView turboMotionChoice;
    private TextView oledModeChoice;
    private TextView fadeRowsChoice;
    private TextView settingsKeyPanelChoice;
    private TextView recentAppsChoice;
    private TextView tileMenuChoice;
    private TextView screensaverChoice;
    private TextView clockStyleChoice;
    private TextView screenBlankerChoice;
    private TextView doubleHomeSaverChoice;
    private TextView adaptiveWallpaperChoice;
    private TextView panelOpacityChoice;
    private TextView remapYoutubeChoice;
    private TextView remapNetflixChoice;
    private TextView remapPrimeChoice;
    private TextView remapHotstarChoice;
    private TextView remapSonyLivChoice;
    private TextView remapLiveTvChoice;
    private TextView recentAppsTriggerChoice;
    private TextView keyHelperChoice;
    private TextView followThemeChoice;

    private int columns;
    private int rowsBelowDock;
    private int dockOpacity;
    private int recentAppsTrigger;
    private int defaultIdleMinutes;
    private boolean animations;
    private boolean advancedEffects;
    private boolean ambientGlow;
    private boolean dockGlass;
    private boolean showStats;
    private boolean showBluetoothPill;
    private boolean showInputsPill;
    private boolean showNetworkPill;
    private boolean wifiStatusColor;
    private boolean iconOnlyButtons;
    private boolean cinematicHome;
    private boolean turboMotion;
    private boolean oledMode;
    private boolean screenBlanker;
    private boolean doubleHomeSaver;
    private boolean adaptiveWallpaper;
    private int clockStyle;
    private int panelOpacity;
    private boolean fadeRows;
    private boolean settingsKeyPanel;
    private boolean tileMenu;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_launcher_settings);
        choices = getSharedPreferences(Config.SETTINGS_NAME, MODE_PRIVATE);
        Config config = Config.load(this);
        boolean touchControls = getResources().getBoolean(R.bool.touch_controls);

        View btnBack = findViewById(R.id.btnBackSettings);
        if (btnBack != null) {
            btnBack.setVisibility(touchControls ? View.VISIBLE : View.GONE);
            btnBack.setOnClickListener(v -> finish());
        }

        View reorderChoice = findViewById(R.id.reorderChoice);
        reorderChoice.setVisibility(config.launcherSettingsButton || touchControls ? View.VISIBLE : View.GONE);
        reorderChoice.setOnClickListener(v -> {
            setResult(RESULT_OK, new Intent().putExtra(EXTRA_REORDER, true));
            finish();
        });

        applyConfigState(config);

        int[] ids = {R.id.columns4, R.id.columns5, R.id.columns6, R.id.columns7};
        for (int i = 0; i < ids.length; i++) {
            final int value = i + 4;
            columnChoices[i] = findViewById(ids[i]);
            columnChoices[i].setOnClickListener(v -> {
                if (columns == value) return;
                columns = value;
                choices.edit().putInt("columns", value).apply();
                changed();
                refresh();
            });
        }
        int[] rowIds = {R.id.rows0, R.id.rows1, R.id.rows2, R.id.rows3};
        for (int i = 0; i < rowIds.length; i++) {
            final int value = i;
            rowChoices[i] = findViewById(rowIds[i]);
            rowChoices[i].setOnClickListener(v -> {
                if (rowsBelowDock == value) return;
                rowsBelowDock = value;
                choices.edit().putInt(Config.ROWS_BELOW_DOCK_KEY, value).apply();
                changed();
                refresh();
            });
        }
        int[] dockIds = {R.id.dock100, R.id.dock70, R.id.dock50, R.id.dock30};
        for (int i = 0; i < dockIds.length; i++) {
            final int value = DOCK_OPACITIES[i];
            dockChoices[i] = findViewById(dockIds[i]);
            dockChoices[i].setOnClickListener(v -> {
                if (dockOpacity == value) return;
                dockOpacity = value;
                choices.edit().putInt(Config.DOCK_OPACITY_KEY, value).apply();
                changed();
                refresh();
            });
        }
        if (getResources().getBoolean(R.bool.rtl_app_grid)) {
            reverseRow(columnChoices);
            reverseRow(rowChoices);
            reverseRow(dockChoices);
        }

        wallpaperChoice = findViewById(R.id.wallpaperChoice);
        wallpaperChoice.setOnClickListener(v -> showWallpaperPicker());
        animationsChoice = findViewById(R.id.animationsChoice);
        animationsChoice.setOnClickListener(v -> {
            animations = !animations;
            if (!animations) advancedEffects = false;
            choices.edit().putBoolean("animations", animations)
                    .putBoolean("advanced_effects", advancedEffects).apply();
            changed();
            refresh();
        });
        advancedChoice = findViewById(R.id.advancedChoice);
        advancedChoice.setOnClickListener(v -> {
            if (!animations) return;
            if (advancedEffects) {
                setAdvanced(false);
            } else {
                showDialog(new AlertDialog.Builder(this)
                        .setTitle(R.string.advanced_effects)
                        .setMessage(R.string.advanced_effects_warning)
                        .setPositiveButton(R.string.enable, (dialog, which) -> setAdvanced(true))
                        .setNegativeButton(android.R.string.cancel, null));
            }
        });
        ambientGlowChoice = findViewById(R.id.ambientGlowChoice);
        ambientGlowChoice.setOnClickListener(v -> {
            ambientGlow = !ambientGlow;
            choices.edit().putBoolean("ambient_glow", ambientGlow).apply();
            changed();
            refresh();
        });
        dockGlassChoice = findViewById(R.id.dockGlassChoice);
        dockGlassChoice.setOnClickListener(v -> {
            dockGlass = !dockGlass;
            choices.edit().putBoolean("dock_glass", dockGlass).apply();
            changed();
            refresh();
        });
        cinematicChoice = findViewById(R.id.cinematicChoice);
        cinematicChoice.setOnClickListener(v -> {
            cinematicHome = !cinematicHome;
            choices.edit().putBoolean("cinematic_home", cinematicHome).apply();
            changed();
            refresh();
        });
        turboMotionChoice = findViewById(R.id.turboMotionChoice);
        turboMotionChoice.setOnClickListener(v -> {
            turboMotion = !turboMotion;
            choices.edit().putBoolean("turbo_motion", turboMotion).apply();
            syncSystemAnimationScale(turboMotion);
            changed();
            refresh();
        });
        oledModeChoice = findViewById(R.id.oledModeChoice);
        oledModeChoice.setOnClickListener(v -> {
            oledMode = !oledMode;
            choices.edit().putBoolean("oled_mode", oledMode).apply();
            changed();
            refresh();
        });
        showStatsChoice = findViewById(R.id.showStatsChoice);
        showStatsChoice.setOnClickListener(v -> {
            showStats = !showStats;
            choices.edit().putBoolean("show_stats", showStats).apply();
            changed();
            refresh();
        });
        showBluetoothChoice = findViewById(R.id.showBluetoothChoice);
        showBluetoothChoice.setOnClickListener(v -> {
            showBluetoothPill = !showBluetoothPill;
            choices.edit().putBoolean("show_bluetooth_pill", showBluetoothPill).apply();
            changed();
            refresh();
        });
        showInputsChoice = findViewById(R.id.showInputsChoice);
        showInputsChoice.setOnClickListener(v -> {
            showInputsPill = !showInputsPill;
            choices.edit().putBoolean("show_inputs_pill", showInputsPill).apply();
            changed();
            refresh();
        });
        showNetworkChoice = findViewById(R.id.showNetworkChoice);
        showNetworkChoice.setOnClickListener(v -> {
            showNetworkPill = !showNetworkPill;
            choices.edit().putBoolean("show_network_pill", showNetworkPill).apply();
            changed();
            refresh();
        });
        wifiStatusColorChoice = findViewById(R.id.wifiStatusColorChoice);
        wifiStatusColorChoice.setOnClickListener(v -> {
            wifiStatusColor = !wifiStatusColor;
            choices.edit().putBoolean("wifi_status_color", wifiStatusColor).apply();
            changed();
            refresh();
        });
        iconOnlyButtonsChoice = findViewById(R.id.iconOnlyButtonsChoice);
        iconOnlyButtonsChoice.setOnClickListener(v -> {
            iconOnlyButtons = !iconOnlyButtons;
            choices.edit().putBoolean("icon_only_buttons", iconOnlyButtons).apply();
            changed();
            refresh();
        });
        fadeRowsChoice = findViewById(R.id.fadeRowsChoice);
        fadeRowsChoice.setOnClickListener(v -> {
            fadeRows = !fadeRows;
            choices.edit().putBoolean("fade_rows", fadeRows).apply();
            changed();
            refresh();
        });
        settingsKeyPanelChoice = findViewById(R.id.settingsKeyPanelChoice);
        settingsKeyPanelChoice.setOnClickListener(v -> {
            settingsKeyPanel = !settingsKeyPanel;
            choices.edit().putBoolean("settings_key_panel", settingsKeyPanel).apply();
            changed();
            refresh();
        });
        recentAppsChoice = findViewById(R.id.recentAppsChoice);
        recentAppsChoice.setOnClickListener(v -> startActivity(new Intent(this, RecentsActivity.class)));
        tileMenuChoice = findViewById(R.id.tileMenuChoice);
        tileMenuChoice.setOnClickListener(v -> {
            tileMenu = !tileMenu;
            choices.edit().putBoolean("tile_menu", tileMenu).apply();
            changed();
            refresh();
        });
        screensaverChoice = findViewById(R.id.screensaverChoice);
        screensaverChoice.setOnClickListener(v -> showScreensaverPicker());
        clockStyleChoice = findViewById(R.id.clockStyleChoice);
        clockStyleChoice.setOnClickListener(v -> {
            clockStyle = (clockStyle + 1) % 3;
            choices.edit().putInt("clock_style", clockStyle).apply();
            changed();
            refresh();
        });
        screenBlankerChoice = findViewById(R.id.screenBlankerChoice);
        screenBlankerChoice.setOnClickListener(v -> {
            screenBlanker = !screenBlanker;
            choices.edit().putBoolean("screen_blanker", screenBlanker).apply();
            changed();
            refresh();
        });
        screenBlankerChoice.setOnLongClickListener(v -> {
            startActivity(new Intent(this, BlankActivity.class));
            return true;
        });
        doubleHomeSaverChoice = findViewById(R.id.doubleHomeSaverChoice);
        doubleHomeSaverChoice.setOnClickListener(v -> {
            doubleHomeSaver = !doubleHomeSaver;
            choices.edit().putBoolean("double_home_saver", doubleHomeSaver).apply();
            changed();
            refresh();
        });
        adaptiveWallpaperChoice = findViewById(R.id.adaptiveWallpaperChoice);
        adaptiveWallpaperChoice.setOnClickListener(v -> {
            adaptiveWallpaper = !adaptiveWallpaper;
            choices.edit().putBoolean("adaptive_wallpaper", adaptiveWallpaper).apply();
            changed();
            refresh();
        });

        settingsRoot = findViewById(R.id.settingsRoot);
        if (settingsRoot != null) settingsRoot.setBackgroundColor(getScrimColor(panelOpacity));
        panelOpacityChoice = findViewById(R.id.panelOpacityChoice);
        panelOpacityChoice.setOnClickListener(v -> {
            if (panelOpacity == 75) panelOpacity = 50;
            else if (panelOpacity == 50) panelOpacity = 25;
            else if (panelOpacity == 25) panelOpacity = 100;
            else panelOpacity = 75;
            choices.edit().putInt("panel_opacity", panelOpacity).apply();
            if (settingsRoot != null) settingsRoot.setBackgroundColor(getScrimColor(panelOpacity));
            changed();
            refresh();
        });

        remapYoutubeChoice = findViewById(R.id.remapYoutubeChoice);
        remapYoutubeChoice.setOnClickListener(v -> showAppPicker("remap_youtube", R.string.remap_youtube_label));
        remapNetflixChoice = findViewById(R.id.remapNetflixChoice);
        remapNetflixChoice.setOnClickListener(v -> showAppPicker("remap_netflix", R.string.remap_netflix_label));
        remapPrimeChoice = findViewById(R.id.remapPrimeChoice);
        remapPrimeChoice.setOnClickListener(v -> showAppPicker("remap_prime", R.string.remap_prime_label));
        remapHotstarChoice = findViewById(R.id.remapHotstarChoice);
        remapHotstarChoice.setOnClickListener(v -> showAppPicker("remap_hotstar", R.string.remap_hotstar_label));
        remapSonyLivChoice = findViewById(R.id.remapSonyLivChoice);
        remapSonyLivChoice.setOnClickListener(v -> showAppPicker("remap_sonyliv", R.string.remap_sonyliv_label));
        remapLiveTvChoice = findViewById(R.id.remapLiveTvChoice);
        remapLiveTvChoice.setOnClickListener(v -> showAppPicker("remap_livetv", R.string.remap_livetv_label));

        recentAppsTriggerChoice = findViewById(R.id.recentAppsTriggerChoice);
        recentAppsTriggerChoice.setOnClickListener(v -> {
            recentAppsTrigger = (recentAppsTrigger + 1) % 5;
            choices.edit().putInt("recent_apps_trigger", recentAppsTrigger).apply();
            changed();
            refresh();
        });

        keyHelperChoice = findViewById(R.id.keyHelperChoice);
        keyHelperChoice.setOnClickListener(v -> {
            if (ServiceRepair.canWriteSecureSettings(this)) {
                boolean enabled = ServiceRepair.enableAllNow(this);
                refresh();
                Toast.makeText(this,
                        enabled ? R.string.key_helpers_enabled : R.string.key_helpers_open_settings,
                        Toast.LENGTH_SHORT).show();
                if (!enabled) open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } else {
                Toast.makeText(this, R.string.key_helpers_open_settings, Toast.LENGTH_LONG).show();
                open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            }
        });

        followThemeChoice = findViewById(R.id.followThemeChoice);
        followThemeChoice.setOnClickListener(v -> {
            if (!hasOnTvChoices()) return;
            choices.edit().remove("columns").remove(Config.ROWS_BELOW_DOCK_KEY).remove("animations")
                    .remove("advanced_effects").remove(Config.WALLPAPER_CHOICE_KEY)
                    .remove(Config.DOCK_OPACITY_KEY)
                    .remove("ambient_glow").remove("dock_glass")
                    .remove("show_stats").remove("show_bluetooth_pill")
                    .remove("show_inputs_pill").remove("show_network_pill")
                    .remove("wifi_status_color").remove("icon_only_buttons")
                    .remove("cinematic_home").remove("fade_rows")
                    .remove("settings_key_panel").remove("tile_menu")
                    .remove("turbo_motion").remove("clock_style")
                    .remove("oled_mode").remove("screen_blanker")
                    .remove("double_home_saver").remove("home_idle_clock_minutes")
                    .remove("adaptive_wallpaper").remove("panel_opacity")
                    .remove("remap_youtube").remove("remap_netflix").remove("remap_prime")
                    .remove("remap_hotstar").remove("remap_sonyliv").remove("remap_livetv")
                    .remove("recent_apps_trigger").remove(Config.WALLPAPER_CUSTOM_LABEL_KEY).commit();
            new File(getFilesDir(), Config.WALLPAPER_NAME).delete();
            new File(getFilesDir(), Config.CUSTOM_WALLPAPER_NAME).delete();
            applyConfigState(Config.load(this));
            if (settingsRoot != null) settingsRoot.setBackgroundColor(getScrimColor(panelOpacity));
            changed();
            refresh();
        });

        findViewById(R.id.defaultHomeChoice).setOnClickListener(v -> {
            Toast.makeText(this, R.string.home_settings_help, Toast.LENGTH_LONG).show();
            open(new Intent(Settings.ACTION_HOME_SETTINGS));
        });
        findViewById(R.id.tvSettingsChoice).setOnClickListener(v ->
                open(SystemSettings.intent(this, Settings.ACTION_SETTINGS)));

        refresh();
        if (config.launcherSettingsButton) reorderChoice.requestFocus();
        else columnChoices[Math.max(0, Math.min(columns - 4, 3))].requestFocus();
    }

    private void applyConfigState(Config config) {
        columns = config.columns;
        rowsBelowDock = config.rowsBelowDock;
        dockOpacity = config.dockOpacity;
        animations = config.animations;
        advancedEffects = config.animations && config.advancedEffects;
        ambientGlow = config.ambientGlow;
        dockGlass = config.dockGlass;
        showStats = config.showStats;
        showBluetoothPill = config.showBluetoothPill;
        showInputsPill = config.showInputsPill;
        showNetworkPill = config.showNetworkPill;
        wifiStatusColor = config.wifiStatusColor;
        iconOnlyButtons = config.iconOnlyButtons;
        cinematicHome = config.cinematicHome;
        turboMotion = config.turboMotion;
        oledMode = config.oledMode;
        screenBlanker = config.screenBlanker;
        doubleHomeSaver = config.doubleHomeSaver;
        adaptiveWallpaper = config.adaptiveWallpaper;
        clockStyle = config.clockStyle;
        panelOpacity = config.panelOpacity;
        recentAppsTrigger = config.recentAppsTrigger;
        defaultIdleMinutes = config.homeIdleClockMinutes;
        fadeRows = config.fadeRows;
        settingsKeyPanel = config.settingsKeyPanel;
        tileMenu = config.tileMenu;
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    protected void onDestroy() {
        dismissActiveDialog();
        wallpaperExecutor.shutdownNow();
        super.onDestroy();
    }

    private void showDialog(AlertDialog.Builder builder) {
        dismissActiveDialog();
        if (isFinishing() || isDestroyed()) return;
        activeDialog = builder.create();
        activeDialog.setOnDismissListener(d -> {
            if (activeDialog == d) activeDialog = null;
        });
        activeDialog.show();
    }

    private void dismissActiveDialog() {
        if (activeDialog != null) {
            try {
                activeDialog.dismiss();
            } catch (Exception ignored) {
            }
            activeDialog = null;
        }
    }

    private void syncSystemAnimationScale(boolean turbo) {
        if (!ServiceRepair.canWriteSecureSettings(this)) return;
        String scale = turbo ? "0.5" : "1.0";
        try {
            Settings.Global.putString(getContentResolver(), Settings.Global.WINDOW_ANIMATION_SCALE, scale);
            Settings.Global.putString(getContentResolver(), Settings.Global.TRANSITION_ANIMATION_SCALE, scale);
        } catch (RuntimeException ignored) {
        }
    }

    private void reverseRow(TextView[] views) {
        LinearLayout row = (LinearLayout) views[0].getParent();
        row.removeAllViews();
        for (int i = views.length - 1; i >= 0; i--) row.addView(views[i]);
    }

    private boolean isCustomWallpaperActive() {
        File custom = new File(getFilesDir(), Config.CUSTOM_WALLPAPER_NAME);
        return Config.WALLPAPER_CHOICE_CUSTOM.equals(choices.getString(Config.WALLPAPER_CHOICE_KEY, null))
                && custom.isFile() && custom.length() > 0;
    }

    private void showWallpaperPicker() {
        String asset = Config.findAssetWallpaper(getAssets());
        String defaultLabel = asset != null
                ? getString(R.string.wallpaper_asset) + " (" + asset + ")"
                : getString(R.string.wallpaper_none);
        boolean customActive = isCustomWallpaperActive();
        String browseLabel = getString(R.string.wallpaper_browse_tv);
        String customLabel = choices.getString(Config.WALLPAPER_CUSTOM_LABEL_KEY, null);
        if (customActive && customLabel != null && !customLabel.isEmpty()) {
            browseLabel += " (" + customLabel + ")";
        }
        String[] options = {
                defaultLabel,
                browseLabel,
                getString(R.string.wallpaper_pick_app)
        };
        int checked = customActive ? 1 : 0;
        showDialog(new AlertDialog.Builder(this)
                .setTitle(R.string.wallpaper_label)
                .setSingleChoiceItems(options, checked, (dialog, which) -> {
                    dialog.dismiss();
                    if (which == 0) {
                        choices.edit().remove(Config.WALLPAPER_CHOICE_KEY)
                                .remove(Config.WALLPAPER_CUSTOM_LABEL_KEY).apply();
                        new File(getFilesDir(), Config.WALLPAPER_NAME).delete();
                        new File(getFilesDir(), Config.CUSTOM_WALLPAPER_NAME).delete();
                        changed();
                        Toast.makeText(this, R.string.wallpaper_applied, Toast.LENGTH_SHORT).show();
                        refresh();
                    } else if (which == 1) {
                        browseTvStorageImages();
                    } else {
                        openExternalImagePicker();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null));
    }

    private void browseTvStorageImages() {
        String perm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? Manifest.permission.READ_MEDIA_IMAGES
                : Manifest.permission.READ_EXTERNAL_STORAGE;
        if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{perm}, REQUEST_WALLPAPER_PERMISSION);
            return;
        }
        scanAndShowTvImages();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_WALLPAPER_PERMISSION) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                scanAndShowTvImages();
            } else {
                Toast.makeText(this, R.string.wallpaper_permission_denied, Toast.LENGTH_LONG).show();
            }
        }
    }

    private void scanAndShowTvImages() {
        wallpaperExecutor.execute(() -> {
            LinkedHashMap<String, Uri> found = new LinkedHashMap<>();
            LinkedHashMap<String, String> labels = new LinkedHashMap<>();
            collectMediaStoreImages(found, labels);
            collectDirectoryImages(found, labels);
            List<Uri> uris = new ArrayList<>(found.values());
            List<String> names = new ArrayList<>(labels.values());
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (uris.isEmpty()) {
                    Toast.makeText(this, R.string.wallpaper_no_images, Toast.LENGTH_LONG).show();
                    return;
                }
                showDialog(new AlertDialog.Builder(this)
                        .setTitle(R.string.wallpaper_pick_title)
                        .setItems(names.toArray(new String[0]), (d, which) ->
                                importWallpaperFromUri(uris.get(which), names.get(which)))
                        .setNegativeButton(android.R.string.cancel, null));
            });
        });
    }

    private void collectMediaStoreImages(LinkedHashMap<String, Uri> found, LinkedHashMap<String, String> labels) {
        String[] projection = {
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
                MediaStore.Images.Media.DATA
        };
        try (Cursor c = getContentResolver().query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection, null, null, MediaStore.Images.Media.DATE_MODIFIED + " DESC")) {
            if (c == null) return;
            int idCol = c.getColumnIndex(MediaStore.Images.Media._ID);
            int nameCol = c.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME);
            int bucketCol = c.getColumnIndex(MediaStore.Images.Media.BUCKET_DISPLAY_NAME);
            int dataCol = c.getColumnIndex(MediaStore.Images.Media.DATA);
            while (c.moveToNext() && found.size() < 100) {
                long id = idCol >= 0 ? c.getLong(idCol) : -1L;
                if (id < 0) continue;
                String name = nameCol >= 0 ? c.getString(nameCol) : null;
                String bucket = bucketCol >= 0 ? c.getString(bucketCol) : null;
                String path = dataCol >= 0 ? c.getString(dataCol) : null;
                if (path != null && path.contains("/.thumbnails")) continue;
                String key = path != null ? path : ("media:" + id);
                if (found.containsKey(key)) continue;
                String title = (name != null && !name.isEmpty()) ? name : ("Image " + id);
                String display = (bucket != null && !bucket.isEmpty()) ? title + " (" + bucket + ")" : title;
                found.put(key, ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id));
                labels.put(key, display);
            }
        } catch (Exception ignored) {
        }
    }

    private void collectDirectoryImages(LinkedHashMap<String, Uri> found, LinkedHashMap<String, String> labels) {
        List<File> roots = new ArrayList<>();
        File ext = Environment.getExternalStorageDirectory();
        if (ext != null && ext.isDirectory()) {
            roots.add(new File(ext, "Pictures"));
            roots.add(new File(ext, "Download"));
            roots.add(new File(ext, "Downloads"));
            roots.add(new File(ext, "DCIM"));
            roots.add(ext);
        }
        File[] storage = new File("/storage").listFiles();
        if (storage != null) {
            for (File vol : storage) {
                String n = vol.getName();
                if (vol.isDirectory() && !"emulated".equals(n) && !"self".equals(n)) {
                    roots.add(vol);
                }
            }
        }
        for (File dir : roots) {
            scanFolder(dir, dir == ext ? 0 : 2, found, labels);
        }
    }

    private static void scanFolder(File dir, int depth, LinkedHashMap<String, Uri> found,
            LinkedHashMap<String, String> labels) {
        if (dir == null || !dir.isDirectory() || found.size() >= 120) return;
        File[] entries = dir.listFiles();
        if (entries == null) return;
        Arrays.sort(entries, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File f : entries) {
            if (found.size() >= 120) return;
            String name = f.getName();
            if (name.startsWith(".")) continue;
            if (f.isDirectory()) {
                if (depth > 0) scanFolder(f, depth - 1, found, labels);
                continue;
            }
            String lower = name.toLowerCase(Locale.ROOT);
            if (!(lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                    || lower.endsWith(".png") || lower.endsWith(".webp"))) continue;
            if (!f.isFile() || f.length() == 0) continue;
            String path = f.getAbsolutePath();
            if (!found.containsKey(path)) {
                String parent = f.getParentFile() != null ? f.getParentFile().getName() : "";
                found.put(path, Uri.fromFile(f));
                labels.put(path, parent.isEmpty() ? name : name + " (" + parent + ")");
            }
        }
    }

    private void openExternalImagePicker() {
        PackageManager pm = getPackageManager();
        List<Intent> candidates = new ArrayList<>();
        List<String> pickerLabels = new ArrayList<>();
        Map<String, Intent> unique = new LinkedHashMap<>();

        Intent getContent = new Intent(Intent.ACTION_GET_CONTENT)
                .setType("image/*")
                .addCategory(Intent.CATEGORY_OPENABLE);
        addNonStubPickers(pm, getContent, unique);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            addNonStubPickers(pm, new Intent(MediaStore.ACTION_PICK_IMAGES), unique);
        }

        if (unique.isEmpty()) {
            browseTvStorageImages();
            return;
        }
        for (Map.Entry<String, Intent> entry : unique.entrySet()) {
            Intent target = entry.getValue();
            ResolveInfo info = pm.resolveActivity(target, 0);
            String label = info != null ? info.loadLabel(pm).toString() : entry.getKey();
            candidates.add(target);
            pickerLabels.add(label);
        }
        if (candidates.size() == 1) {
            launchWallpaperPickerIntent(candidates.get(0));
            return;
        }
        showDialog(new AlertDialog.Builder(this)
                .setTitle(R.string.wallpaper_pick_app)
                .setItems(pickerLabels.toArray(new String[0]), (d, which) ->
                        launchWallpaperPickerIntent(candidates.get(which)))
                .setNegativeButton(android.R.string.cancel, null));
    }

    private static void addNonStubPickers(PackageManager pm, Intent base, Map<String, Intent> out) {
        for (ResolveInfo ri : pm.queryIntentActivities(base, PackageManager.MATCH_DEFAULT_ONLY)) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (TV_DOCUMENTS_STUB_PKG.equals(pkg)) continue;
            String compKey = pkg + "/" + ri.activityInfo.name;
            if (!out.containsKey(compKey)) {
                Intent specific = new Intent(base)
                        .setComponent(new ComponentName(pkg, ri.activityInfo.name))
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                out.put(compKey, specific);
            }
        }
    }

    private void launchWallpaperPickerIntent(Intent intent) {
        try {
            startActivityForResult(intent, REQUEST_PICK_WALLPAPER);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_PICK_WALLPAPER && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            importWallpaperFromUri(uri, resolveDisplayName(uri));
        }
    }

    private String resolveDisplayName(Uri uri) {
        if ("file".equalsIgnoreCase(uri.getScheme()) && uri.getPath() != null) {
            return new File(uri.getPath()).getName();
        }
        try (Cursor cursor = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                String name = cursor.getString(0);
                if (name != null && !name.trim().isEmpty()) return name.trim();
            }
        } catch (Exception ignored) {
        }
        String last = uri.getLastPathSegment();
        return last != null && !last.trim().isEmpty() ? last.trim() : getString(R.string.wallpaper_custom);
    }

    private void importWallpaperFromUri(Uri uri, String displayName) {
        final String cleanLabel = displayName != null && !displayName.trim().isEmpty()
                ? displayName.trim() : getString(R.string.wallpaper_custom);
        final ContentResolver cr = getContentResolver();
        wallpaperExecutor.execute(() -> {
            File target = new File(getFilesDir(), Config.CUSTOM_WALLPAPER_NAME);
            File temp = new File(getFilesDir(), Config.CUSTOM_WALLPAPER_NAME + ".tmp");
            boolean ok = false;
            try {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                try (InputStream in = cr.openInputStream(uri)) {
                    if (in != null) BitmapFactory.decodeStream(in, null, bounds);
                }
                int w = bounds.outWidth;
                int h = bounds.outHeight;
                if (w > 0 && h > 0) {
                    boolean directFit = (long) w * h <= WallpaperSize.MAX_PIXELS && w <= 3840 && h <= 2160;
                    if (directFit) {
                        try (InputStream in = cr.openInputStream(uri);
                             FileOutputStream out = new FileOutputStream(temp)) {
                            if (in != null) {
                                byte[] buf = new byte[8192];
                                int n;
                                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                                ok = temp.isFile() && temp.length() > 0;
                            }
                        }
                        if (ok) {
                            BitmapFactory.Options verify = new BitmapFactory.Options();
                            verify.inSampleSize = 4;
                            Bitmap probe = BitmapFactory.decodeFile(temp.getPath(), verify);
                            ok = probe != null;
                            if (probe != null) probe.recycle();
                        }
                    } else {
                        int sample = WallpaperSize.sampleSize(w, h, 1920, 1080);
                        while (!WallpaperSize.accepted(w / sample, h / sample) && sample < 64) sample *= 2;
                        BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
                        decodeOpts.inSampleSize = sample;
                        decodeOpts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                        Bitmap bmp;
                        try (InputStream in = cr.openInputStream(uri)) {
                            bmp = in != null ? BitmapFactory.decodeStream(in, null, decodeOpts) : null;
                        }
                        if (bmp != null) {
                            try (FileOutputStream out = new FileOutputStream(temp)) {
                                ok = bmp.compress(Bitmap.CompressFormat.JPEG, 92, out);
                            } finally {
                                bmp.recycle();
                            }
                        }
                    }
                }
                if (ok && temp.isFile() && temp.length() > 0) {
                    if (target.exists()) target.delete();
                    ok = temp.renameTo(target);
                }
            } catch (Exception | OutOfMemoryError ignored) {
                ok = false;
            } finally {
                if (temp.exists()) temp.delete();
            }
            final boolean imported = ok;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (!imported) {
                    Toast.makeText(this, R.string.wallpaper_load_failed, Toast.LENGTH_LONG).show();
                    return;
                }
                choices.edit()
                        .putString(Config.WALLPAPER_CHOICE_KEY, Config.WALLPAPER_CHOICE_CUSTOM)
                        .putString(Config.WALLPAPER_CUSTOM_LABEL_KEY, cleanLabel)
                        .apply();
                changed();
                Toast.makeText(this, R.string.wallpaper_applied, Toast.LENGTH_SHORT).show();
                refresh();
            });
        });
    }

    private void showScreensaverPicker() {
        String[] labels = new String[SCREENSAVER_TIMEOUTS.length];
        for (int i = 0; i < SCREENSAVER_TIMEOUTS.length; i++) {
            int mins = SCREENSAVER_TIMEOUTS[i];
            labels[i] = mins == 0 ? getString(R.string.screensaver_off)
                    : getString(R.string.screensaver_minutes, mins);
        }
        int current = choices.getInt("home_idle_clock_minutes", defaultIdleMinutes);
        int checked = 2;
        for (int i = 0; i < SCREENSAVER_TIMEOUTS.length; i++) {
            if (SCREENSAVER_TIMEOUTS[i] == current) {
                checked = i;
                break;
            }
        }
        showDialog(new AlertDialog.Builder(this)
                .setTitle(R.string.screensaver_dialog_title)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialog.dismiss();
                    int chosenMins = SCREENSAVER_TIMEOUTS[which];
                    choices.edit().putInt("home_idle_clock_minutes", chosenMins).apply();
                    changed();
                    refresh();
                })
                .setPositiveButton(R.string.test_screensaver_now, (dialog, which) ->
                        startActivity(new Intent(this, ClockActivity.class)))
                .setNegativeButton(android.R.string.cancel, null));
    }

    private static class AppEntry implements Comparable<AppEntry> {
        final String label;
        final String packageName;
        AppEntry(String label, String packageName) {
            this.label = label;
            this.packageName = packageName;
        }
        @Override
        public int compareTo(AppEntry other) {
            return this.label.compareToIgnoreCase(other.label);
        }
    }

    private void showAppPicker(String prefKey, int titleRes) {
        PackageManager pm = getPackageManager();
        Map<String, String> appMap = new HashMap<>();
        for (String category : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            Intent query = new Intent(Intent.ACTION_MAIN).addCategory(category);
            for (ResolveInfo ri : pm.queryIntentActivities(query, 0)) {
                if (ri.activityInfo != null && ri.activityInfo.packageName != null) {
                    String pkg = ri.activityInfo.packageName;
                    if (!appMap.containsKey(pkg) && !pkg.equals(getPackageName())) {
                        CharSequence label = ri.loadLabel(pm);
                        appMap.put(pkg, label != null ? label.toString() : pkg);
                    }
                }
            }
        }
        List<AppEntry> apps = new ArrayList<>();
        for (Map.Entry<String, String> entry : appMap.entrySet()) {
            apps.add(new AppEntry(entry.getValue(), entry.getKey()));
        }
        Collections.sort(apps);

        String currentPkg = choices.getString(prefKey, null);
        String[] items = new String[apps.size() + 2];
        items[0] = getString(R.string.remap_default);
        int checked = 0;
        for (int i = 0; i < apps.size(); i++) {
            AppEntry app = apps.get(i);
            items[i + 1] = app.label;
            if (app.packageName.equals(currentPkg)) {
                checked = i + 1;
            }
        }
        items[items.length - 1] = getString(R.string.remap_none);
        if ("none".equals(currentPkg)) {
            checked = items.length - 1;
        }

        showDialog(new AlertDialog.Builder(this)
                .setTitle(titleRes)
                .setSingleChoiceItems(items, checked, (dialog, which) -> {
                    dialog.dismiss();
                    if (which == 0) {
                        choices.edit().remove(prefKey).apply();
                        Toast.makeText(this, getString(R.string.remap_applied,
                                getString(titleRes), getString(R.string.remap_default)), Toast.LENGTH_SHORT).show();
                    } else if (which == items.length - 1) {
                        choices.edit().putString(prefKey, "none").apply();
                        Toast.makeText(this, getString(R.string.remap_applied,
                                getString(titleRes), getString(R.string.remap_none)), Toast.LENGTH_SHORT).show();
                    } else {
                        AppEntry chosen = apps.get(which - 1);
                        choices.edit().putString(prefKey, chosen.packageName).apply();
                        Toast.makeText(this, getString(R.string.remap_applied,
                                getString(titleRes), chosen.label), Toast.LENGTH_SHORT).show();
                    }
                    changed();
                    refresh();
                })
                .setNegativeButton(android.R.string.cancel, null));
    }

    private String getAppLabel(String pkg) {
        if (pkg == null) return getString(R.string.remap_default);
        if ("none".equals(pkg) || pkg.isEmpty()) return getString(R.string.remap_none);
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            CharSequence label = pm.getApplicationLabel(info);
            return label != null ? label.toString() : pkg;
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    private void changed() {
        setResult(RESULT_OK);
        choices.edit().putLong(Config.SETTINGS_REVISION_KEY,
                choices.getLong(Config.SETTINGS_REVISION_KEY, 0) + 1).apply();
    }

    private void setAdvanced(boolean enabled) {
        advancedEffects = enabled;
        choices.edit().putBoolean("advanced_effects", enabled).apply();
        changed();
        refresh();
    }

    private void refresh() {
        for (int i = 0; i < columnChoices.length; i++) {
            columnChoices[i].setSelected(columns == i + 4);
        }
        for (int i = 0; i < rowChoices.length; i++) {
            rowChoices[i].setSelected(rowsBelowDock == i);
        }
        for (int i = 0; i < dockChoices.length; i++) {
            dockChoices[i].setSelected(dockOpacity == DOCK_OPACITIES[i]);
        }
        animationsChoice.setText(getString(R.string.animations_state,
                getString(animations ? R.string.on : R.string.off)));
        advancedChoice.setText(getString(R.string.advanced_effects_state,
                getString(advancedEffects ? R.string.on : R.string.off)));
        advancedChoice.setEnabled(animations);
        advancedChoice.setFocusable(animations);
        advancedChoice.setAlpha(animations ? 1f : 0.5f);
        ambientGlowChoice.setText(getString(R.string.ambient_glow_state,
                getString(ambientGlow ? R.string.on : R.string.off)));
        dockGlassChoice.setText(getString(R.string.dock_glass_state,
                getString(dockGlass ? R.string.on : R.string.off)));
        cinematicChoice.setText(getString(R.string.cinematic_home_state,
                getString(cinematicHome ? R.string.on : R.string.off)));
        turboMotionChoice.setText(getString(R.string.turbo_motion_state,
                getString(turboMotion ? R.string.on : R.string.off)));
        oledModeChoice.setText(getString(R.string.oled_mode_state,
                getString(oledMode ? R.string.on : R.string.off)));
        showStatsChoice.setText(getString(R.string.show_stats_state,
                getString(showStats ? R.string.on : R.string.off)));
        showBluetoothChoice.setText(getString(R.string.show_bluetooth_pill_state,
                getString(showBluetoothPill ? R.string.on : R.string.off)));
        showInputsChoice.setText(getString(R.string.show_inputs_pill_state,
                getString(showInputsPill ? R.string.on : R.string.off)));
        showNetworkChoice.setText(getString(R.string.show_network_pill_state,
                getString(showNetworkPill ? R.string.on : R.string.off)));
        wifiStatusColorChoice.setText(getString(R.string.wifi_status_color_state,
                getString(wifiStatusColor ? R.string.on : R.string.off)));
        iconOnlyButtonsChoice.setText(getString(R.string.icon_only_buttons_state,
                getString(iconOnlyButtons ? R.string.on : R.string.off)));
        fadeRowsChoice.setText(getString(R.string.fade_rows_state,
                getString(fadeRows ? R.string.on : R.string.off)));
        settingsKeyPanelChoice.setText(getString(R.string.settings_key_panel_state,
                getString(settingsKeyPanel ? R.string.settings_key_panel_quick : R.string.settings_key_panel_system)));
        recentAppsChoice.setText(getString(R.string.recent_apps_title));
        tileMenuChoice.setText(getString(R.string.tile_menu_state,
                getString(tileMenu ? R.string.on : R.string.off)));

        int idleMins = choices.getInt("home_idle_clock_minutes", defaultIdleMinutes);
        screensaverChoice.setText(getString(R.string.screensaver_choice_label,
                idleMins == 0 ? getString(R.string.screensaver_off) : getString(R.string.screensaver_minutes, idleMins)));

        String clockStyleLabel;
        if (clockStyle == 1) clockStyleLabel = getString(R.string.clock_style_bold);
        else if (clockStyle == 2) clockStyleLabel = getString(R.string.clock_style_digital);
        else clockStyleLabel = getString(R.string.clock_style_minimal);
        clockStyleChoice.setText(getString(R.string.clock_style_state, clockStyleLabel));

        screenBlankerChoice.setText(getString(R.string.screen_blanker_state,
                getString(screenBlanker ? R.string.on : R.string.off)));
        doubleHomeSaverChoice.setText(getString(R.string.double_home_saver_state,
                getString(doubleHomeSaver ? R.string.on : R.string.off)));
        adaptiveWallpaperChoice.setText(getString(R.string.adaptive_wallpaper_state,
                getString(adaptiveWallpaper ? R.string.on : R.string.off)));
        panelOpacityChoice.setText(getString(R.string.panel_opacity_state, panelOpacity + "%"));

        remapYoutubeChoice.setText(getString(R.string.remap_youtube_format,
                getAppLabel(choices.getString("remap_youtube", null))));
        remapNetflixChoice.setText(getString(R.string.remap_netflix_format,
                getAppLabel(choices.getString("remap_netflix", null))));
        remapPrimeChoice.setText(getString(R.string.remap_prime_format,
                getAppLabel(choices.getString("remap_prime", null))));
        remapHotstarChoice.setText(getString(R.string.remap_hotstar_format,
                getAppLabel(choices.getString("remap_hotstar", null))));
        remapSonyLivChoice.setText(getString(R.string.remap_sonyliv_format,
                getAppLabel(choices.getString("remap_sonyliv", null))));
        remapLiveTvChoice.setText(getString(R.string.remap_livetv_format,
                getAppLabel(choices.getString("remap_livetv", null))));

        String triggerName;
        switch (recentAppsTrigger) {
            case 1: triggerName = getString(R.string.recent_trigger_hold_home); break;
            case 2: triggerName = getString(R.string.recent_trigger_livetv); break;
            case 3: triggerName = getString(R.string.recent_trigger_menu); break;
            case 4: triggerName = getString(R.string.recent_trigger_guide); break;
            default: triggerName = getString(R.string.recent_trigger_patchwall); break;
        }
        recentAppsTriggerChoice.setText(getString(R.string.recent_apps_trigger_state, triggerName));

        boolean helperActive = ServiceRepair.isAnyServiceEnabled(this);
        keyHelperChoice.setText(getString(R.string.key_helpers_state,
                getString(helperActive ? R.string.key_helpers_active : R.string.key_helpers_off)));
        keyHelperChoice.setSelected(helperActive);

        String wallpaperDisplay;
        if (isCustomWallpaperActive()) {
            String customLabel = choices.getString(Config.WALLPAPER_CUSTOM_LABEL_KEY, null);
            wallpaperDisplay = (customLabel != null && !customLabel.isEmpty())
                    ? customLabel : getString(R.string.wallpaper_custom);
        } else {
            String asset = Config.findAssetWallpaper(getAssets());
            wallpaperDisplay = asset != null ? asset : getString(R.string.wallpaper_none);
        }
        wallpaperChoice.setText(getString(R.string.wallpaper_state, wallpaperDisplay));
        followThemeChoice.setSelected(!hasOnTvChoices());
    }

    private boolean hasOnTvChoices() {
        return choices.contains("columns") || choices.contains(Config.ROWS_BELOW_DOCK_KEY)
                || choices.contains("animations") || choices.contains("advanced_effects")
                || choices.contains(Config.WALLPAPER_CHOICE_KEY) || choices.contains(Config.DOCK_OPACITY_KEY)
                || choices.contains("ambient_glow") || choices.contains("dock_glass")
                || choices.contains("show_stats") || choices.contains("show_bluetooth_pill")
                || choices.contains("show_inputs_pill") || choices.contains("show_network_pill")
                || choices.contains("wifi_status_color") || choices.contains("icon_only_buttons")
                || choices.contains("cinematic_home") || choices.contains("fade_rows")
                || choices.contains("settings_key_panel") || choices.contains("tile_menu")
                || choices.contains("turbo_motion") || choices.contains("clock_style")
                || choices.contains("oled_mode") || choices.contains("screen_blanker")
                || choices.contains("double_home_saver") || choices.contains("home_idle_clock_minutes")
                || choices.contains("adaptive_wallpaper") || choices.contains("panel_opacity")
                || choices.contains("remap_youtube") || choices.contains("remap_netflix")
                || choices.contains("remap_prime") || choices.contains("remap_hotstar")
                || choices.contains("remap_sonyliv") || choices.contains("remap_livetv")
                || choices.contains("recent_apps_trigger");
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_LONG).show();
        }
    }

    /** Frosted dark scrim scaled smoothly across 25%-100% opacity choices. */
    static int getScrimColor(int percent) {
        int clamped = Math.max(0, Math.min(100, percent));
        int alpha = Math.round(85 + (clamped / 100f) * 135f);
        return (alpha << 24) | 0x080C14;
    }

    /** Translucent frosted glass panel background scaled cleanly across 25%-100% opacity. */
    static android.graphics.drawable.GradientDrawable createGlassPanelDrawable(float density, int percent) {
        int clamped = Math.max(0, Math.min(100, percent));
        int topAlpha = Math.round(45 + (clamped / 100f) * 145f);
        int bottomAlpha = Math.min(220, topAlpha + 24);
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{(topAlpha << 24) | 0x222630, (bottomAlpha << 24) | 0x12151C});
        d.setCornerRadius(20f * density);
        d.setStroke(Math.max(1, Math.round(density)), 0x40FFFFFF);
        return d;
    }
}
