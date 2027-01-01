// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.rules.douyin;

import android.animation.ObjectAnimator;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.view.View;
import android.view.WindowManager;
import android.view.inspector.WindowInspector;

/** Change only the handle's appearance, never the system gesture region. */
public final class GestureBarSystemUI {
    public static final String ACTION = "com.hypermax.douyin.REVEAL_GESTURE_BAR";

    private final Handler main = new Handler(Looper.getMainLooper());
    private IBinder owner;
    private IBinder.DeathRecipient death;
    private ObjectAnimator fade;
    private float originalAlpha;

    public void update(Context context, Intent intent) {
        var extras = intent.getExtras();
        IBinder token = extras == null ? null : extras.getBinder("owner");
        if (token == null) return;
        // ObjectAnimator keeps a weak target, so a replaced navigation window can be collected.
        View handle = fade == null ? null : (View) fade.getTarget();
        if (!intent.getBooleanExtra("hidden", false)) {
            if (owner != token) return;
            owner.unlinkToDeath(death, 0);
            owner = null;
            int duration = intent.getIntExtra("duration", 410);
            death = null;
            if (handle != null) animate(handle, originalAlpha, Math.clamp(duration, 100, 1000));
            return;
        }
        int id = context.getResources().getIdentifier("home_handle", "id", context.getPackageName());
        if (id == 0) return;
        for (View root : WindowInspector.getGlobalWindowViews()) {
            if (!root.isAttachedToWindow() || root.getDisplay().getDisplayId() != 0) continue;
            if (!(root.getLayoutParams() instanceof WindowManager.LayoutParams lp)
                    || !"NavigationBar0".contentEquals(lp.getTitle())) continue;
            View next = root.findViewById(id);
            if (next == null || (owner == token && next == handle)) return;
            if (next != handle || owner != null) {
                reset();
                originalAlpha = next.getTransitionAlpha();
            }
            // A killed app cannot send a focus-loss broadcast.
            death = () -> main.post(() -> {
                if (owner == token) reset();
            });
            try {
                token.linkToDeath(death, 0);
            } catch (RemoteException alreadyGone) {
                return;
            }
            owner = token;
            animate(next, 0f, 110);
            return;
        }
    }

    private void animate(View handle, float alpha, int duration) {
        if (fade != null) fade.cancel();
        fade = ObjectAnimator.ofFloat(handle, "transitionAlpha", alpha);
        fade.setDuration(duration);
        fade.start();
    }

    public void reset() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(this::reset);
            return;
        }
        if (owner != null) owner.unlinkToDeath(death, 0);
        if (fade != null) {
            fade.cancel();
            if (fade.getTarget() instanceof View handle) handle.setTransitionAlpha(originalAlpha);
        }
        owner = null;
        death = null;
        fade = null;
    }
}
