// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.app;

import com.hchen.database.HookBase;
import com.hypermax.common.utils.PrefsBridge;
import com.hypermax.libhook.base.BaseLoad;
import com.hypermax.libhook.rules.palette.EditorPalette;

@HookBase(targetPackage = "com.miui.mediaeditor", minOSVersion = 4.0F, maxOSVersion = 4.0F)
public class EditorApp extends BaseLoad {
    @Override public void onPackageLoaded() {
        initHook(new com.hypermax.libhook.rules.camera.LocalMonopan(), true);
        initHook(new EditorPalette(), PrefsBridge.getBoolean("palette_editor"));
    }
}
