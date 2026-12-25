package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Displays the bundled assets/ wallpaper (or local theme wallpapers) asynchronously off the main thread
 * while Home is visible, with clean bitmap release on trim/close.
 */
final class WallpaperPlayer {
    private final Context appContext;
    private final FrameLayout root;
    private final ImageView image;
    private final List<File> files;
    private String assetName;
    private boolean oledMode;
    private int backgroundColor;
    private boolean animations;
    private boolean reducedMotion;
    private long interval;
    private String order;
    private final SharedPreferences preferences;
    private final ExecutorService decoder = Executors.newSingleThreadExecutor();
    private final Random random = new Random();
    private final int width;
    private final int height;
    /** config wallpaper_true_color: ARGB_8888 instead of RGB_565. */
    private Bitmap.Config bitmapConfig;
    /** wallpaper_dim as an ARGB black, painted into each picture once instead of a full-screen shade view. */
    private int dimColor;
    /** The picture on screen, released once the next one has been drawn. */
    private Bitmap current;
    private boolean active;
    private boolean closed;
    private boolean loading;
    private int loadGeneration;
    private String displayed = "";
    /** wallpaper_captions: the shown picture's name from wallpapers/captions.txt; null when off or there are none. */
    private TextView caption;
    private Map<String, String> names;
    /** wallpaper_moods: the collection's groups by time of day; empty rotates through all of it. */
    private Map<String, Set<String>> moods;
    private final String latitude, longitude;
    private LocalDate sunDay;
    private int[] sun;

    WallpaperPlayer(Context context, FrameLayout root, Config config) {
        this.appContext = context.getApplicationContext();
        this.root = root;
        files = new ArrayList<>(config.wallpapers);
        assetName = config.wallpaperAsset;
        oledMode = config.oledMode;
        backgroundColor = config.backgroundColor;
        animations = config.animations;
        reducedMotion = config.reducedMotion;
        interval = config.wallpaperRotationMinutes * 60_000L;
        bitmapConfig = config.wallpaperTrueColor ? Bitmap.Config.ARGB_8888 : Bitmap.Config.RGB_565;
        dimColor = config.wallpaperDim > 0 ? (config.wallpaperDim * 255 / 100) << 24 : 0;
        order = config.wallpaperOrder;
        preferences = appContext.getSharedPreferences("wallpaper_rotation", Context.MODE_PRIVATE);
        moods = config.wallpaperMoods;
        latitude = moods.isEmpty() ? "" : appContext.getString(R.string.latitude);
        longitude = moods.isEmpty() ? "" : appContext.getString(R.string.longitude);

        syncCollectionKey();
        DisplayMetrics metrics = appContext.getResources().getDisplayMetrics();
        width = Math.max(1, metrics.widthPixels);
        height = Math.max(1, metrics.heightPixels);
        image = new ImageView(appContext);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        names = config.wallpaperCaptions && config.wallpaperEnabled && !files.isEmpty() && !oledMode
                ? WallpaperCaptions.read(files.get(0).getParentFile()) : Collections.emptyMap();
        caption = names.isEmpty() ? null : makeCaption(appContext, root);
        if (hasEnabledVisuals(config)) {
            attachImageView();
            showFirstAsync(false);
        } else {
            root.setBackgroundColor(oledMode ? 0xFF000000 : backgroundColor);
        }
    }

    private void syncCollectionKey() {
        String collection = collectionKey(files, assetName);
        if (!collection.equals(preferences.getString("collection", ""))) {
            preferences.edit().putString("collection", collection)
                    .remove("image").remove("changed").apply();
        }
    }

    private boolean hasEnabledVisuals(Config config) {
        return !config.oledMode && config.wallpaperEnabled
                && (!TextUtils.isEmpty(assetName) || !files.isEmpty());
    }

    private void attachImageView() {
        if (image.getParent() == null) {
            root.addView(image, 0, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        image.setVisibility(View.VISIBLE);
    }

    private void showFirstAsync(boolean fade) {
        if (closed || oledMode) return;
        if (!TextUtils.isEmpty(assetName)) {
            loadAssetAsync(assetName, fade);
            return;
        }
        String previous = preferences.getString("image", "");
        List<File> playable = playable();
        File first = WallpaperRotation.find(playable, previous);
        if (first == null) first = WallpaperRotation.pick(playable, previous, order, random);
        if (first != null) {
            loadFileAsync(first, fade, previous, 0L);
        }
    }

    void start() {
        if (oledMode) {
            stop();
            return;
        }
        active = true;
        update();
    }

    void stop() {
        active = false;
    }

    void trimMemory() {
        loadGeneration++;
        loading = false;
        displayed = "";
        image.animate().cancel();
        image.setImageDrawable(null);
        if (current != null) {
            current.recycle();
            current = null;
        }
        root.setBackgroundColor(oledMode ? 0xFF000000 : backgroundColor);
    }

    boolean hasWallpaper() {
        return !oledMode && (!TextUtils.isEmpty(assetName) || !files.isEmpty());
    }

    boolean isShowing() {
        return image != null && image.getDrawable() != null && !displayed.isEmpty();
    }

    void reload(Config config) {
        loadGeneration++;
        loading = false;
        files.clear();
        files.addAll(config.wallpapers);
        assetName = config.wallpaperAsset;
        oledMode = config.oledMode;
        backgroundColor = config.backgroundColor;
        animations = config.animations;
        reducedMotion = config.reducedMotion;
        interval = config.wallpaperRotationMinutes * 60_000L;
        bitmapConfig = config.wallpaperTrueColor ? Bitmap.Config.ARGB_8888 : Bitmap.Config.RGB_565;
        dimColor = config.wallpaperDim > 0 ? (config.wallpaperDim * 255 / 100) << 24 : 0;
        order = config.wallpaperOrder;
        moods = config.wallpaperMoods;
        syncCollectionKey();
        names = config.wallpaperCaptions && config.wallpaperEnabled && !files.isEmpty() && !oledMode
                ? WallpaperCaptions.read(files.get(0).getParentFile()) : Collections.emptyMap();
        if (caption != null) {
            caption.animate().cancel();
            caption.setAlpha(0f);
        } else if (!names.isEmpty()) {
            caption = makeCaption(appContext, root);
        }
        trimMemory();
        if (hasEnabledVisuals(config)) {
            attachImageView();
            showFirstAsync(false);
        } else {
            image.setVisibility(View.GONE);
            image.setColorFilter(null);
        }
    }

    private List<File> playable() {
        if (moods.isEmpty()) return files;
        LocalDateTime now = LocalDateTime.now();
        if (!now.toLocalDate().equals(sunDay)) {
            sunDay = now.toLocalDate();
            sun = WallpaperMood.sun(sunDay, latitude, longitude, ZoneId.systemDefault());
        }
        return WallpaperMood.select(files, moods,
                WallpaperMood.timeOfDay(now.getHour() * 60 + now.getMinute(), sun[0], sun[1]));
    }

    void close() {
        active = false;
        closed = true;
        loadGeneration++;
        loading = false;
        decoder.shutdownNow();
        if (caption != null) caption.animate().cancel();
        image.animate().cancel();
        image.setColorFilter(null);
        image.setImageDrawable(null);
        if (current != null) {
            current.recycle();
            current = null;
        }
    }

    void update() {
        if (!active || closed || loading || oledMode) return;
        if (!TextUtils.isEmpty(assetName)) {
            if (displayed.isEmpty() || image.getDrawable() == null) {
                loadAssetAsync(assetName, false);
            }
            return;
        }
        if (files.isEmpty()) return;
        String previous = preferences.getString("image", "");
        List<File> playable = playable();
        File selected = WallpaperRotation.find(playable, previous);
        long changed = preferences.getLong("changed", 0);
        if (selected == null || WallpaperRotation.due(changed, System.currentTimeMillis(), interval)) {
            selected = WallpaperRotation.pick(playable, previous, order, random);
        }
        if (selected == null) return;
        if (selected.getName().equals(displayed) && image.getDrawable() != null) return;
        loadFileAsync(selected, !displayed.isEmpty(), previous, changed);
    }

    private void loadAssetAsync(String path, boolean fade) {
        if (closed || loading || TextUtils.isEmpty(path)) return;
        final int gen = ++loadGeneration;
        loading = true;
        decoder.execute(() -> {
            Bitmap bitmap = decodeAsset(path);
            root.post(() -> {
                if (gen == loadGeneration) loading = false;
                if (closed || oledMode || gen != loadGeneration) {
                    if (bitmap != null) bitmap.recycle();
                    return;
                }
                if (bitmap == null) {
                    root.setBackgroundColor(backgroundColor);
                    return;
                }
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                show(bitmap, fade && animations && !reducedMotion);
                root.setBackground(null);
                displayed = "asset:" + path;
            });
        });
    }

    private void loadFileAsync(File next, boolean fade, String previous, long changed) {
        final int gen = ++loadGeneration;
        loading = true;
        decoder.execute(() -> {
            Bitmap bitmap = decodeFile(next);
            root.post(() -> {
                if (gen == loadGeneration) loading = false;
                if (closed || oledMode || gen != loadGeneration) {
                    if (bitmap != null) bitmap.recycle();
                    return;
                }
                if (bitmap == null) {
                    files.remove(next);
                    Log.w("TvHome.Wallpaper", "Skipping unreadable image: " + next.getName());
                    if (!files.isEmpty()) {
                        update();
                    } else {
                        root.setBackgroundColor(backgroundColor);
                    }
                    return;
                }
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                show(bitmap, fade && animations && !reducedMotion);
                root.setBackground(null);
                displayed = next.getName();
                showCaption(fade);
                if (!displayed.equals(previous) || changed == 0) {
                    preferences.edit().putString("image", displayed)
                            .putLong("changed", System.currentTimeMillis()).apply();
                }
            });
        });
    }

    private static TextView makeCaption(Context context, FrameLayout root) {
        float dp = context.getResources().getDisplayMetrics().density;
        TextView text = new TextView(context);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        text.setTextColor(0xD9FFFFFF);
        text.setShadowLayer(6 * dp, 0, dp, 0xCC000000);
        text.setSingleLine(true);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setMaxWidth(Math.round(520 * dp));
        text.setFocusable(false);
        text.setAlpha(0f);
        try {
            text.setTypeface(UiFont.get(context, R.string.font_regular));
        } catch (Exception ignored) {
        }
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        params.topMargin = Math.round(110 * dp);
        params.setMarginEnd(Math.round(62 * dp));
        root.addView(text, params);
        return text;
    }

    private void showCaption(boolean fade) {
        if (caption == null) return;
        String name = names.get(displayed);
        caption.animate().cancel();
        if (name == null) {
            caption.setAlpha(0f);
            return;
        }
        caption.setContentDescription(name);
        if (!fade || caption.getAlpha() == 0f) {
            caption.setText(name);
            caption.setAlpha(1f);
            return;
        }
        caption.animate().alpha(0f).setDuration(250).withEndAction(() -> {
            if (!closed) {
                caption.setText(name);
                caption.animate().alpha(1f).setDuration(350).start();
            }
        }).start();
    }

    private static String collectionKey(List<File> images, String assetPath) {
        StringBuilder key = new StringBuilder();
        for (File file : images) key.append(file.getName()).append(':').append(file.length()).append(';');
        if (!TextUtils.isEmpty(assetPath)) key.append("asset:").append(assetPath);
        return key.toString();
    }

    private void show(Bitmap bitmap, boolean fade) {
        Bitmap old = current;
        current = bitmap;
        image.animate().cancel();
        if (fade) {
            image.setAlpha(0f);
            image.setImageBitmap(bitmap);
            image.animate().alpha(1f).setDuration(200).start();
        } else {
            image.setAlpha(1f);
            image.setImageBitmap(bitmap);
        }
        if (old != null && old != bitmap) {
            image.postDelayed(() -> {
                if (!old.isRecycled()) old.recycle();
            }, 500);
        }
    }

    private Bitmap decodeFile(File file) {
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), options);
            if (!prepareDecodeOptions(options)) return null;
            Bitmap decoded = BitmapFactory.decodeFile(file.getPath(), options);
            return finalizeDecodedBitmap(decoded);
        } catch (Exception | OutOfMemoryError failure) {
            return null;
        }
    }

    private Bitmap decodeAsset(String assetPath) {
        AssetManager assets = appContext.getAssets();
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            try (InputStream in = assets.open(assetPath)) {
                BitmapFactory.decodeStream(in, null, options);
            }
            if (!prepareDecodeOptions(options)) return null;
            Bitmap decoded;
            try (InputStream in = assets.open(assetPath)) {
                decoded = BitmapFactory.decodeStream(in, null, options);
            }
            return finalizeDecodedBitmap(decoded);
        } catch (Exception | OutOfMemoryError failure) {
            return null;
        }
    }

    private boolean prepareDecodeOptions(BitmapFactory.Options options) {
        int imgW = options.outWidth, imgH = options.outHeight;
        if (imgW <= 0 || imgH <= 0) return false;
        int sample = WallpaperSize.sampleSize(imgW, imgH, this.width, this.height);
        if (!WallpaperSize.accepted(imgW / sample, imgH / sample)) return false;
        options.inJustDecodeBounds = false;
        options.inSampleSize = sample;
        int[] scale = WallpaperSize.coverScale(imgW / sample, imgH / sample, this.width, this.height);
        if (scale != null) {
            options.inScaled = true;
            options.inDensity = scale[0];
            options.inTargetDensity = scale[1];
        } else {
            options.inScaled = false;
        }
        options.inPreferredConfig = bitmapConfig;
        options.inMutable = dimColor != 0;
        return true;
    }

    private Bitmap finalizeDecodedBitmap(Bitmap decoded) {
        if (decoded == null) return null;
        if (dimColor != 0) new Canvas(decoded).drawColor(dimColor);
        Bitmap gpu = decoded.copy(Bitmap.Config.HARDWARE, false);
        if (gpu == null) return decoded;
        decoded.recycle();
        return gpu;
    }

    void applyAdaptiveTone(boolean enabled, String weatherSummary) {
        if (oledMode || !enabled || image == null) {
            if (image != null) image.setColorFilter(null);
            return;
        }

        int hour = java.time.LocalTime.now().getHour();
        String summary = weatherSummary != null ? weatherSummary.toLowerCase() : "";

        if (summary.contains("rain") || summary.contains("drizzle") || summary.contains("storm") || summary.contains("shower")) {
            image.setColorFilter(new PorterDuffColorFilter(0x381E293B, PorterDuff.Mode.SRC_ATOP));
        } else if (summary.contains("cloud") || summary.contains("overcast") || summary.contains("fog") || summary.contains("mist")) {
            image.setColorFilter(new PorterDuffColorFilter(0x22334155, PorterDuff.Mode.SRC_ATOP));
        } else {
            if (hour >= 6 && hour < 12) {
                image.setColorFilter(new PorterDuffColorFilter(0x18FFB347, PorterDuff.Mode.SRC_ATOP));
            } else if (hour >= 12 && hour < 17) {
                image.setColorFilter(null);
            } else if (hour >= 17 && hour < 20) {
                image.setColorFilter(new PorterDuffColorFilter(0x28FF7A00, PorterDuff.Mode.SRC_ATOP));
            } else {
                image.setColorFilter(new PorterDuffColorFilter(0x440B132B, PorterDuff.Mode.SRC_ATOP));
            }
        }
    }
}
