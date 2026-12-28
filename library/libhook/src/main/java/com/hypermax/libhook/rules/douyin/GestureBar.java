// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.rules.douyin;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.provider.Settings;
import android.view.PixelCopy;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;

import com.hypermax.common.utils.PrefsBridge;
import com.hypermax.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public final class GestureBar extends BaseHook {
    private final int mode;

    public GestureBar(int mode) {
        this.mode = mode;
    }

    @Override public void init() {
        if (mode == 3) {
            hookAllConstructors("com.ss.android.ugc.aweme.homepage.tab.bottom.ui.tabbar.container.MainBottomTabContainer", new IMethodHook() {
                @Override public void after(HookParam param) {
                    View tabs = (View) param.getThisObject();
                    tabs.addOnLayoutChangeListener(MATCH_BACKGROUND);
                }
            });
            boolean hideLiveBar = PrefsBridge.getBoolean("douyin_hide_live_bar");
            findAndHookMethod(Activity.class, "onResume", new IMethodHook() {
                @Override public void after(HookParam param) {
                    Activity activity = (Activity) param.getThisObject();
                    if (!"com.ss.android.ugc.aweme.live.LivePlayActivity".equals(
                            activity.getComponentName().getClassName())) return;
                    // Apply after the player has configured its own window.
                    activity.getWindow().getDecorView().post(() -> {
                        if (!usesGestures(activity)) return;
                        Window window = activity.getWindow();
                        if (hideLiveBar) {
                            hideBar(window, true);
                        } else {
                            window.setDecorFitsSystemWindows(false);
                            window.setNavigationBarContrastEnforced(false);
                            window.setNavigationBarColor(Color.TRANSPARENT);
                        }
                    });
                }
            });
            return;
        }
        findAndHookMethod(Activity.class, "onWindowFocusChanged", boolean.class, new IMethodHook() {
            @Override public void after(HookParam param) {
                Activity activity = (Activity) param.getThisObject();
                if (Boolean.TRUE.equals(param.getArgs()[0]) && usesGestures(activity))
                    hideBar(activity.getWindow(), mode == 2);
            }
        });
    }

    private static boolean usesGestures(Activity activity) {
        return !activity.isFinishing() && !activity.isInMultiWindowMode() &&
                Settings.Secure.getInt(activity.getContentResolver(), "navigation_mode", -1) == 2;
    }

    private static void hideBar(Window window, boolean transientBars) {
        WindowInsetsController controller = window.getInsetsController();
        if (controller == null) return;
        controller.setSystemBarsBehavior(transientBars
                ? WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                : WindowInsetsController.BEHAVIOR_DEFAULT);
        controller.hide(WindowInsets.Type.navigationBars());
    }

    // The full-width layer behind the buttons changes color when switching tabs.
    // Leave the tab bounds and the system gesture area untouched.
    private static final View.OnLayoutChangeListener MATCH_BACKGROUND = (view, l, t, r, b, ol, ot, or, ob) -> {
        if (!(view instanceof ViewGroup tabs) || !tabs.isShown()) return;
        Context context = tabs.getContext();
        while (context instanceof ContextWrapper wrapper && !(context instanceof Activity)) {
            context = wrapper.getBaseContext();
        }
        if (!(context instanceof Activity activity) ||
                Settings.Secure.getInt(activity.getContentResolver(), "navigation_mode", -1) != 2) return;
        tabs.removeOnLayoutChangeListener(GestureBar.MATCH_BACKGROUND);
        var matcher = new BarMatcher(tabs, activity);
        tabs.addOnAttachStateChangeListener(matcher);
        tabs.getViewTreeObserver().addOnPreDrawListener(matcher);
    };

    private static final class BarMatcher implements ViewTreeObserver.OnPreDrawListener,
            View.OnAttachStateChangeListener {
        private final ViewGroup tabs;
        private final Activity activity;
        private final Window window;
        private final int[] position = new int[2];
        private Bitmap strip;
        private boolean pending;
        private long lastSample;

        BarMatcher(ViewGroup tabs, Activity activity) {
            this.tabs = tabs;
            this.activity = activity;
            this.window = activity.getWindow();
        }

        @Override public void onViewAttachedToWindow(View v) {
            v.getViewTreeObserver().addOnPreDrawListener(this);
        }

        @Override public void onViewDetachedFromWindow(View v) {
            v.getViewTreeObserver().removeOnPreDrawListener(this);
        }

        private int solidColor() {
            for (int i = tabs.getChildCount() - 1; i >= 0; i--) {
                View layer = tabs.getChildAt(i);
                if (layer.getVisibility() != View.VISIBLE || layer.getWidth() != tabs.getWidth()
                        || layer.getBottom() != tabs.getHeight()) continue;
                if (layer.getAlpha() == 1f && layer.getBackground() instanceof ColorDrawable bg
                        && Color.alpha(bg.getColor()) == 255) return bg.getColor();
                break;
            }
            return Color.TRANSPARENT;
        }

        private boolean visible() {
            if (!tabs.isShown() || !tabs.hasWindowFocus() || activity.isInMultiWindowMode()) return false;
            WindowInsets insets = tabs.getRootWindowInsets();
            if (insets == null || insets.isVisible(WindowInsets.Type.ime())) return false;
            tabs.getLocationInWindow(position);
            int bottom = window.getDecorView().getHeight() - insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
            return position[1] + tabs.getHeight() == bottom && tabs.getHeight() > 1;
        }

        @Override public boolean onPreDraw() {
            int color = solidColor();
            if (color != Color.TRANSPARENT) {
                if ((window.getNavigationBarColor() != color || window.isNavigationBarContrastEnforced())
                        && visible()) apply(color);
            } else if (!pending && tabs.isHardwareAccelerated() && visible()) {
                // Coalesce redraws, including the last frame of a short transition.
                // Never request a draw just to sample an idle tab bar.
                pending = true;
                tabs.getViewTreeObserver().registerFrameCommitCallback(() -> {
                    long delay = 100 - (android.os.SystemClock.uptimeMillis() - lastSample);
                    if (delay > 0 && tabs.isAttachedToWindow()) tabs.postDelayed(this::sample, delay);
                    else sample();
                });
            }
            return true;
        }

        private void sample() {
            pending = false;
            if (!visible() || solidColor() != Color.TRANSPARENT) return;
            if (strip == null) strip = Bitmap.createBitmap(9, 1, Bitmap.Config.ARGB_8888);
            int bottom = position[1] + tabs.getHeight();
            Rect row = new Rect(position[0], bottom - 1, position[0] + tabs.getWidth(), bottom);
            lastSample = android.os.SystemClock.uptimeMillis();
            pending = true;
            try {
                PixelCopy.request(window, row, strip, result -> {
                    pending = false;
                    if (result != PixelCopy.SUCCESS || !visible() || solidColor() != Color.TRANSPARENT) return;
                    int red = 0, green = 0, blue = 0;
                    for (int i = 0; i < strip.getWidth(); i++) {
                        int pixel = strip.getPixel(i, 0);
                        red += Color.red(pixel);
                        green += Color.green(pixel);
                        blue += Color.blue(pixel);
                    }
                    int n = strip.getWidth();
                    apply(Color.rgb(red / n, green / n, blue / n));
                }, tabs.getHandler());
            } catch (IllegalArgumentException detachedSurface) {
                pending = false;
            }
        }

        private void apply(int color) {
            if (window.isNavigationBarContrastEnforced()) window.setNavigationBarContrastEnforced(false);
            if (window.getNavigationBarColor() != color) window.setNavigationBarColor(color);
            WindowInsetsController bars = window.getInsetsController();
            int mask = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            int appearance = Color.luminance(color) > 0.5f ? mask : 0;
            if (bars != null && (bars.getSystemBarsAppearance() & mask) != appearance)
                bars.setSystemBarsAppearance(appearance, mask);
        }
    }
}
