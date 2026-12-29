// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.rules.douyin;

import android.animation.ObjectAnimator;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;
import android.view.inspector.WindowInspector;

/** Fade the real handle across the app-to-launcher window handoff. */
public final class GestureBarSystemUI {
    public static final String ACTION = "com.hypermax.douyin.REVEAL_GESTURE_BAR";

    public static void reveal(Context context, Intent intent) {
        int duration = intent.getIntExtra("duration", 410);
        long elapsed = SystemClock.uptimeMillis() - intent.getLongExtra("start", 0);
        if (duration < 100 || duration > 1000 || elapsed < 0 || elapsed >= duration) return;
        int id = context.getResources().getIdentifier("home_handle", "id", context.getPackageName());
        if (id == 0) return;
        for (View root : WindowInspector.getGlobalWindowViews()) {
            if (!root.isAttachedToWindow() || root.getDisplay().getDisplayId() != 0) continue;
            if (!(root.getLayoutParams() instanceof WindowManager.LayoutParams lp)
                    || !"NavigationBar0".contentEquals(lp.getTitle())) continue;
            View handle = root.findViewById(id);
            if (handle == null) return;
            ObjectAnimator fade = ObjectAnimator.ofFloat(handle, "transitionAlpha", 0f, 1f);
            fade.setAutoCancel(true);
            fade.setDuration(duration);
            fade.start();
            fade.setCurrentPlayTime(elapsed);
            return;
        }
    }
}
