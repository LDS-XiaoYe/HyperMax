// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.rules.douyin;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.BroadcastOptions;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.os.Looper;
import android.os.MessageQueue;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsAnimationControlListener;
import android.view.WindowInsetsAnimationController;
import android.view.WindowInsetsController;

import java.lang.ref.WeakReference;
import java.util.Arrays;

import com.hypermax.common.log.LogStatusManager;
import com.hypermax.common.utils.PrefsBridge;
import com.hypermax.libhook.base.BaseHook;
import com.hypermax.libhook.utils.api.ThreadPoolManager;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public final class GestureBar extends BaseHook {
    private final int mode;
    private boolean logObserverScheduled;

    // Called on the UI thread. Keep the observer's Binder work off the
    // startup path and never retain the Activity in the queued callback.
    private void scheduleLogObserver(Activity activity) {
        if (logObserverScheduled) return;
        logObserverScheduled = true;
        Context app = activity.getApplication();
        MessageQueue queue = Looper.myQueue();
        MessageQueue.IdleHandler idle = () -> {
            ThreadPoolManager.submit(() -> LogStatusManager.attachHookLogLevelObserver(app));
            return false;
        };
        queue.addIdleHandler(idle);
        registerHotReloadCleanup(() -> queue.removeIdleHandler(idle));
    }

    public GestureBar(int mode) {
        this.mode = mode;
    }

    @Override public void init() {
        if (mode == 3) {
            hookAllConstructors("com.ss.android.ugc.aweme.homepage.tab.bottom.ui.tabbar.container.MainBottomTabContainer", new IMethodHook() {
                @Override public void after(HookParam param) {
                    View tabs = (View) param.getThisObject();
                    tabs.addOnLayoutChangeListener(BarMatcher.MATCH_BACKGROUND);
                }
            });
            boolean hideLiveBar = PrefsBridge.getBoolean("douyin_hide_live_bar");
            findAndHookMethod(Activity.class, "onResume", new IMethodHook() {
                @Override public void after(HookParam param) {
                    Activity activity = (Activity) param.getThisObject();
                    scheduleLogObserver(activity);
                    if (!"com.ss.android.ugc.aweme.live.LivePlayActivity".equals(
                            activity.getComponentName().getClassName())) return;
                    // Apply after the player has configured its own window.
                    activity.getWindow().getDecorView().post(() -> {
                        if (!usesGestures(activity)) return;
                        Window window = activity.getWindow();
                        if (hideLiveBar) {
                            hideBar(window, true, false);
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
        boolean swipeHome = mode == 2 && PrefsBridge.getBoolean("douyin_single_swipe_home");
        SwipeHome swipe = swipeHome ? new SwipeHome() : null;
        if (mode == 2) {
            if (swipe != null) {
                // Observe the window before Douyin dispatches or consumes the touch.
                findAndHookMethod("com.android.internal.policy.DecorView", "dispatchTouchEvent", MotionEvent.class, swipe);
                // Keep the handle hidden until the home transition begins.
                hookAllMethods("android.view.InsetsController", "show", new IMethodHook() {
                    @Override public void before(HookParam param) {
                        if (swipe.window == null || param.getThisObject() != swipe.window
                                || !(param.getArgs()[0] instanceof Integer types)
                                || (types & WindowInsets.Type.navigationBars()) == 0) return;
                        if (types == WindowInsets.Type.navigationBars()) param.setResult(null);
                        else param.getArgs()[0] = types & ~WindowInsets.Type.navigationBars();
                    }
                });
            }
            hookAllConstructors("com.ss.android.ugc.aweme.im.business.chat.feature.input.panel.SoftInputResizeFuncLayoutView",
                    new IMethodHook() {
                        @Override public void after(HookParam param) {
                            ((View) param.getThisObject()).addOnLayoutChangeListener(ChatInsets.CHAT_PANEL);
                        }
                    });
        }
        findAndHookMethod(Activity.class, "onWindowFocusChanged", boolean.class, new IMethodHook() {
            @Override public void after(HookParam param) {
                Activity activity = (Activity) param.getThisObject();
                if (!Boolean.TRUE.equals(param.getArgs()[0])) {
                    if (swipe != null && swipe.owner.get() == activity) {
                        swipe.owner.clear();
                        swipe.reset();
                    }
                    return;
                }
                scheduleLogObserver(activity);
                if (usesGestures(activity)) {
                    Window window = activity.getWindow();
                    if (swipe != null) {
                        swipe.owner = new WeakReference<>(activity);
                        // Keep navigation insets from resizing the feed as the handle is revealed.
                        View decor = window.getDecorView();
                        decor.setSystemUiVisibility(decor.getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
                    }
                    hideBar(window, mode == 2 && !swipeHome, mode == 2);
                }
            }
        });
    }

    // HyperOS sends the first swipe to the foreground app while the handle is hidden.
    private static final class SwipeHome implements IMethodHook {
        private WeakReference<Activity> owner = new WeakReference<>(null);
        private long downTime = -1;
        private float startX, startY;
        private int distance;
        private WindowInsetsController window;
        private final int revealMs = PrefsBridge.getInt("douyin_reveal_duration", 410);

        private void reset() {
            window = null;
            downTime = -1;
        }

        @Override public void before(HookParam param) {
            MotionEvent event = (MotionEvent) param.getArgs()[0];
            int action = event.getActionMasked();
            if (action != MotionEvent.ACTION_DOWN) {
                if (downTime == -1 || action == MotionEvent.ACTION_MOVE || event.getDownTime() != downTime) return;
                if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) {
                    reset();
                    return;
                }
                if (action != MotionEvent.ACTION_UP) return;
            }
            Activity activity = owner.get();
            View decor = (View) param.getThisObject();
            if (activity == null || activity.getWindow().peekDecorView() != decor) return;
            if (action == MotionEvent.ACTION_DOWN) {
                reset();
                WindowInsets insets = decor.getRootWindowInsets();
                if (insets == null || insets.isVisible(WindowInsets.Type.ime())
                        || insets.isVisible(WindowInsets.Type.navigationBars())) return;
                int edge = insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom;
                if (edge <= 0 || event.getY() < decor.getHeight() - edge || !usesGestures(activity)) return;
                window = decor.getWindowInsetsController();
                downTime = event.getDownTime();
                startX = event.getX();
                startY = event.getY();
                distance = Math.max(edge * 2, ViewConfiguration.get(activity).getScaledTouchSlop() * 4);
                return;
            }
            float up = startY - event.getY();
            if (up < distance || up < Math.abs(event.getX() - startX) * 1.5f
                    || event.getEventTime() - event.getDownTime() > ViewConfiguration.getLongPressTimeout()
                    || !activity.hasWindowFocus()) {
                reset();
                return;
            }
            // End the app's touch sequence without clicking the tab under the finger.
            MotionEvent cancel = MotionEvent.obtain(event);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            activity.getWindow().superDispatchTouchEvent(cancel);
            cancel.recycle();
            param.setResult(true);
            reset();
            // The launcher owns the navigation surface as soon as the home transition starts.
            Intent reveal = new Intent(GestureBarSystemUI.ACTION).setPackage("com.android.systemui")
                    .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY | Intent.FLAG_RECEIVER_FOREGROUND)
                    .putExtra("duration", revealMs).putExtra("start", android.os.SystemClock.uptimeMillis());
            activity.sendBroadcast(reveal, null, BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle());
            activity.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }

    private static boolean usesGestures(Activity activity) {
        return !activity.isFinishing() && !activity.isInMultiWindowMode() &&
                Settings.Secure.getInt(activity.getContentResolver(), "navigation_mode", -1) == 2;
    }

    private static Activity activityOf(View view) {
        Context context = view.getContext();
        while (context instanceof ContextWrapper wrapper && !(context instanceof Activity)) {
            context = wrapper.getBaseContext();
        }
        return context instanceof Activity activity ? activity : null;
    }

    private static void hideBar(Window window, boolean transientBars, boolean fast) {
        WindowInsetsController controller = window.getInsetsController();
        if (controller == null) return;
        controller.setSystemBarsBehavior(transientBars
                ? WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                : WindowInsetsController.BEHAVIOR_DEFAULT);
        int bars = WindowInsets.Type.navigationBars();
        WindowInsets insets = window.getDecorView().getRootWindowInsets();
        // A resumed window can already report hidden while the launcher handle is still fading out.
        if (!fast || insets == null || insets.isVisible(WindowInsets.Type.ime())) {
            controller.hide(bars);
            return;
        }
        // HyperOS's default navigation bar fade out lasts most of a second.
        controller.controlWindowInsetsAnimation(bars, 110, null, null, new WindowInsetsAnimationControlListener() {
            @Override public void onReady(WindowInsetsAnimationController animation, int types) {
                ValueAnimator fade = ValueAnimator.ofFloat(animation.getCurrentAlpha(), 0f);
                fade.setDuration(110);
                fade.addUpdateListener(frame -> {
                    if (!animation.isReady()) {
                        frame.cancel();
                    } else if (frame.getAnimatedFraction() >= 1f) {
                        animation.finish(false);
                    } else {
                        animation.setInsetsAndAlpha(null, (float) frame.getAnimatedValue(), frame.getAnimatedFraction());
                    }
                });
                fade.start();
            }

            @Override public void onCancelled(WindowInsetsAnimationController animation) {
                if (animation == null) controller.hide(bars);
            }

            @Override public void onFinished(WindowInsetsAnimationController animation) {}
        });
    }

    private static final class ChatInsets implements View.OnAttachStateChangeListener,
            ViewTreeObserver.OnGlobalLayoutListener {
        // A full-screen chat lives in the same activity as the feed. Resize only its
        // content child, keeping the message list, composer and touch bounds together.
        private static final View.OnLayoutChangeListener CHAT_PANEL = (panel, l, t, r, b, ol, ot, or, ob) -> {
            Activity activity = activityOf(panel);
            if (activity == null || !usesGestures(activity)) return;
            View chat = panel;
            while (chat.getParent() instanceof View parent && parent.getId() != android.R.id.content) {
                chat = parent;
            }
            if (chat.getParent() != activity.findViewById(android.R.id.content)
                    || !(chat.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) return;
            panel.removeOnLayoutChangeListener(ChatInsets.CHAT_PANEL);
            var listener = new ChatInsets(panel, chat);
            panel.addOnAttachStateChangeListener(listener);
            listener.onViewAttachedToWindow(panel);
        };

        private final View panel, chat;
        private final int[] location = new int[2];
        private int applied;

        ChatInsets(View panel, View chat) {
            this.panel = panel;
            this.chat = chat;
        }

        @Override public void onViewAttachedToWindow(View view) {
            view.getViewTreeObserver().addOnGlobalLayoutListener(this);
        }

        @Override public void onViewDetachedFromWindow(View view) {
            view.getViewTreeObserver().removeOnGlobalLayoutListener(this);
            setExtra(0);
        }

        @Override public void onGlobalLayout() {
            WindowInsets insets = panel.getRootWindowInsets();
            int extra = 0;
            if (insets != null && insets.isVisible(WindowInsets.Type.ime()) && panel.isShown()) {
                int ime = insets.getInsets(WindowInsets.Type.ime()).bottom;
                int bar = insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom;
                // Douyin sometimes subtracts the gesture inset even though the
                // hidden bar no longer reserves space below the keyboard panel.
                int height = panel.getHeight();
                if (height > 0 && ime - height == bar) {
                    panel.getLocationInWindow(location);
                    if (location[1] + height + applied == panel.getRootView().getHeight()) extra = bar;
                }
            }
            setExtra(extra);
        }

        private void setExtra(int extra) {
            if (applied == extra) return;
            var params = (ViewGroup.MarginLayoutParams) chat.getLayoutParams();
            params.bottomMargin += extra - applied;
            applied = extra;
            chat.setLayoutParams(params);
        }
    }

    private static final class BarMatcher implements ViewTreeObserver.OnPreDrawListener,
            View.OnAttachStateChangeListener {
        // The full-width layer behind the buttons changes color when switching tabs.
        // Leave the tab bounds and the system gesture area untouched.
        private static final View.OnLayoutChangeListener MATCH_BACKGROUND = (view, l, t, r, b, ol, ot, or, ob) -> {
            if (!(view instanceof ViewGroup tabs) || !tabs.isShown()) return;
            Activity activity = activityOf(tabs);
            if (activity == null ||
                    Settings.Secure.getInt(activity.getContentResolver(), "navigation_mode", -1) != 2) return;
            tabs.removeOnLayoutChangeListener(BarMatcher.MATCH_BACKGROUND);
            var matcher = new BarMatcher(tabs, activity);
            tabs.addOnAttachStateChangeListener(matcher);
            tabs.getViewTreeObserver().addOnPreDrawListener(matcher);
        };

        private static final int WIDTH = 31, HEIGHT = 3;
        private static final int JUMP = 24;
        private final ViewGroup tabs;
        private final Activity activity;
        private final Window window;
        private final int[] position = new int[2];
        private int[] pixels;
        private int[] channel;
        private Rect row;
        private Bitmap strip;
        private final Runnable afterFrame = this::scheduleSample;
        private final Runnable readStrip = this::sample;
        private int matched;
        private boolean confirming;
        private int revision;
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
            var observer = v.getViewTreeObserver();
            observer.removeOnPreDrawListener(this);
            observer.unregisterFrameCommitCallback(afterFrame);
            v.removeCallbacks(readStrip);
            revision++;
            pending = false;
            strip = null;
            pixels = channel = null;
            row = null;
            matched = Color.TRANSPARENT;
            confirming = false;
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
            if (!tabs.isShown() || tabs.getAlpha() == 0f || !tabs.hasWindowFocus() || activity.isInMultiWindowMode()) return false;
            WindowInsets insets = tabs.getRootWindowInsets();
            if (insets == null || insets.isVisible(WindowInsets.Type.ime())) return false;
            tabs.getLocationInWindow(position);
            int bottom = window.getDecorView().getHeight() - insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
            return position[1] + tabs.getHeight() == bottom && tabs.getHeight() > 1;
        }

        @Override public boolean onPreDraw() {
            if (!visible()) {
                confirming = false;
                if (pending) revision++;
                return true;
            }
            int color = solidColor();
            if (color != Color.TRANSPARENT) {
                if (pending) revision++;
                // A solid layer already describes this draw. Waiting here would leave
                // the previous tab's color visible for one frame.
                matched = color;
                confirming = false;
            } else if (!pending && tabs.isHardwareAccelerated()) {
                pending = true;
                tabs.getViewTreeObserver().registerFrameCommitCallback(afterFrame);
            }
            // Keep the last stable color if the app resets the bar between videos.
            if (matched != Color.TRANSPARENT && (window.getNavigationBarColor() != matched
                    || window.isNavigationBarContrastEnforced())) apply(matched);
            return true;
        }

        // Recheck a large jump on the next frame, ignoring isolated transition colors.
        private boolean acceptSample(int color) {
            int delta = distance(color, matched);
            if (!confirming && matched != Color.TRANSPARENT && delta > JUMP) {
                confirming = true;
                return false;
            }
            confirming = false;
            if (matched == Color.TRANSPARENT || delta > 2) matched = color;
            return true;
        }

        private void scheduleSample() {
            long delay = (confirming ? 32 : 100) - (android.os.SystemClock.uptimeMillis() - lastSample);
            if (delay > 0 && tabs.isAttachedToWindow()) tabs.postDelayed(readStrip, delay);
            else sample();
        }

        private void sample() {
            if (!visible() || solidColor() != Color.TRANSPARENT) {
                pending = false;
                return;
            }
            if (strip == null) {
                strip = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
                pixels = new int[WIDTH * HEIGHT];
                row = new Rect();
            }
            // Stay above the seam and below tab labels. A channel median ignores
            // isolated icons, badges and highlights instead of tinting the whole bar.
            int height = Math.min(tabs.getHeight() - 1, Math.round(5 * tabs.getResources().getDisplayMetrics().density));
            int bottom = position[1] + tabs.getHeight() - 1;
            row.set(position[0], bottom - height, position[0] + tabs.getWidth(), bottom);
            lastSample = android.os.SystemClock.uptimeMillis();
            int requestRevision = revision;
            Bitmap target = strip;
            try {
                PixelCopy.request(window, row, target, result -> {
                    if (target != strip) return;
                    pending = false;
                    if (requestRevision != revision || result != PixelCopy.SUCCESS ||
                            !visible() || solidColor() != Color.TRANSPARENT) return;
                    strip.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT);
                    int color = sampleColor();
                    if (!acceptSample(color)) {
                        pending = true;
                        scheduleSample();
                    } else {
                        apply(matched);
                    }
                }, tabs.getHandler());
            } catch (IllegalArgumentException detachedSurface) {
                pending = false;
            }
        }

        private int sampleColor() {
            // Uniform strips have the same RGB median regardless of alpha.
            int first = pixels[0] | Color.BLACK;
            for (int i = 1; i < pixels.length; i++) {
                if ((pixels[i] | Color.BLACK) == first) continue;
                if (channel == null) channel = new int[pixels.length];
                return Color.rgb(median(16), median(8), median(0));
            }
            return first;
        }

        private int median(int shift) {
            for (int i = 0; i < pixels.length; i++) channel[i] = (pixels[i] >>> shift) & 255;
            Arrays.sort(channel);
            return channel[channel.length / 2];
        }

        private static int distance(int a, int b) {
            return Math.max(Math.abs(Color.red(a) - Color.red(b)),
                    Math.max(Math.abs(Color.green(a) - Color.green(b)), Math.abs(Color.blue(a) - Color.blue(b))));
        }

        private void apply(int color) {
            if (window.isNavigationBarContrastEnforced()) window.setNavigationBarContrastEnforced(false);
            if (window.getNavigationBarColor() != color) window.setNavigationBarColor(color);
            WindowInsetsController bars = window.getInsetsController();
            int mask = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            if (bars == null) return;
            int current = bars.getSystemBarsAppearance() & mask;
            // Keep the handle from flipping between black and white near the threshold.
            int appearance = Color.luminance(color) > (current == 0 ? 0.55f : 0.45f) ? mask : 0;
            if (current != appearance) bars.setSystemBarsAppearance(appearance, mask);
        }
    }
}
