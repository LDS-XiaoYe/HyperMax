// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.app;

import com.hchen.database.HookBase;
import com.hypermax.common.utils.PrefsBridge;
import com.hypermax.libhook.base.BaseLoad;
import com.hypermax.libhook.rules.douyin.GestureBar;

@HookBase(targetPackage = "com.ss.android.ugc.aweme", minOSVersion = 4.0F, maxOSVersion = 4.0F)
public class DouyinApp extends BaseLoad {
    @Override public void onPackageLoaded() {
        int mode = PrefsBridge.getStringAsInt("douyin_navigation", 0);
        initHook(new GestureBar(mode), mode >= 1 && mode <= 3);
    }
}
