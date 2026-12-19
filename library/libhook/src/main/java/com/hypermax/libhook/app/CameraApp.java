// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.app;

import com.hchen.database.HookBase;
import com.hypermax.common.utils.PrefsBridge;
import com.hypermax.libhook.base.BaseLoad;
import com.hypermax.libhook.rules.camera.CameraMonopan;
import com.hypermax.libhook.rules.camera.LegendaryMoment;
import com.hypermax.libhook.rules.palette.CameraPalette;

@HookBase(targetPackage = "com.android.camera", minOSVersion = 4.0F, maxOSVersion = 4.0F)
public class CameraApp extends BaseLoad {
    @Override public void onPackageLoaded() {
        boolean legendary = PrefsBridge.getBoolean("camera_legendary_moment");
        initHook(new LegendaryMoment(), legendary);
        initHook(new CameraMonopan(), legendary);
        initHook(new CameraPalette(), PrefsBridge.getBoolean("palette_camera"));
    }
}
