/*
 * This file is part of HyperMax.
 *
 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.hypermax.libhook.app.SystemUI;


import com.hchen.database.HookBase;
import com.hypermax.libhook.appbase.systemui.StatusBarActionBootstrap;
import com.hypermax.libhook.base.BaseLoad;
import com.hypermax.libhook.rules.home.dock.DockGlassRendererSystemUI;
import com.hypermax.libhook.rules.home.gesture.HomeExtraGesturesOS4;
import com.hypermax.libhook.rules.home.gesture.HomeQuickSwitchSystemUIOS4;
import com.hypermax.libhook.rules.systemui.navigation.BackGestureWidthOS4;

/** SystemUI endpoints for launcher gestures, recents and the Dock backdrop. */
@HookBase(targetPackage = "com.android.systemui", minSdk = 36, minOSVersion = 4.0F, maxOSVersion = 4.0F)
public class SystemUIB extends BaseLoad {

    @Override
    public void onPackageLoaded() {
        // Launcher Dock / gesture bridge. These must exist before the launcher asks for a frame.
        initHook(new com.hypermax.libhook.rules.home.recent.HomeHideRecentCardsOS4(), true);
        initHook(new HomeExtraGesturesOS4(), true);
        initHook(new HomeQuickSwitchSystemUIOS4(), true);
        initHook(new DockGlassRendererSystemUI(), true);

        // Back-gesture hot zone shared between launcher and SystemUI on OS4.
        initHook(new BackGestureWidthOS4(), true);

        // Launcher action dispatch (home_gesture_enable).
        initHook(new StatusBarActionBootstrap(), true);
    }
}
