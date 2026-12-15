/*
 * This file is part of HyperMax.

 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.

 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.

 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.

 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.hypermax.utils;


import static com.hypermax.Application.isModuleActivated;
import static com.hypermax.common.utils.api.ProjectApi.isRelease;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import com.hypermax.common.log.LogStatusManager;
import com.hypermax.common.log.LoggerHealthChecker;
import com.hypermax.home.banner.HomePageBannerManager;
import com.hypermax.log.XposedLogLoader;
import com.hypermax.common.utils.PrefsBridge;

public class LogServiceUtils {

    // A failed background check is provisional until the foreground sync finishes.
    private static volatile boolean confirmedFailure;

    public static boolean hasConfirmedFailure() {
        return confirmedFailure;
    }

    public static void init(Activity activity) {
        LogStatusManager.onHealthCheckDone(() -> {
            if (LogStatusManager.IS_LOGGER_ALIVE || isRelease()) return;
            // A provider can start the process during boot, before LSPosed logs are available.
            ThreadUtils.postOnBackgroundThread(() -> {
                XposedLogLoader.syncLogsToDatabaseSync(activity.getApplicationContext());
                LogStatusManager.IS_LOGGER_ALIVE = LoggerHealthChecker.isLoggerAlive();
                confirmedFailure = !LogStatusManager.IS_LOGGER_ALIVE;
                new Handler(Looper.getMainLooper()).post(() -> {
                    HomePageBannerManager.invalidateCache();
                    HomePageBannerManager.requestRefresh();
                    if (!activity.isFinishing() && !activity.isDestroyed() && shouldShowLogServiceWarn()) {
                        DialogHelper.showLogServiceWarnDialog(activity);
                    }
                });
            });
        });
    }

    private static boolean shouldShowLogServiceWarn() {
        return confirmedFailure && isModuleActivated &&
            !PrefsBridge.getBoolean("prefs_key_development_close_log_alert_dialog", false);
    }
}
