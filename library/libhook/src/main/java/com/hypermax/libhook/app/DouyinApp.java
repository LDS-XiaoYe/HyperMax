// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.app;

import com.hchen.database.HookBase;
import com.hypermax.common.utils.PrefsBridge;
import com.hypermax.libhook.base.BaseLoad;
import com.hypermax.libhook.rules.douyin.GestureBar;

@HookBase(targetPackage = DouyinApp.PACKAGE, minOSVersion = 4.0F, maxOSVersion = 4.0F)
public class DouyinApp extends BaseLoad {
    public static final String PACKAGE = "com.ss.android.ugc.aweme";

    private final int mode;

    public static int readMode() {
        int mode = PrefsBridge.getStringAsInt("douyin_navigation", 0);
        return mode >= 1 && mode <= 3 ? mode : 0;
    }

    // Keep the no-argument constructor for the generic module loader.
    public DouyinApp() {
        this(readMode());
    }

    public DouyinApp(int mode) {
        this.mode = mode;
    }

    // GestureBar only uses the host window and Android resources.
    @Override protected boolean needsModuleResources() {
        return false;
    }

    @Override public void onPackageLoaded() {
        if (mode != 0) initHook(new GestureBar(mode));
    }
}
