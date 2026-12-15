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
package com.hypermax;

import static android.os.Process.killProcess;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Process;
import android.os.UserManager;

import androidx.annotation.NonNull;

import com.hypermax.common.utils.GlassPopupBridge;
import com.hypermax.common.utils.Os4Appearance;
import com.hypermax.common.log.AndroidLog;
import com.hypermax.common.utils.PrefsBridge;
import com.hypermax.core.versionguard.VersionGuardManager;
import com.hypermax.glass.GlassPopupBridgeImpl;
import com.hypermax.home.banner.HomePageBannerManager;
import com.hypermax.home.safemode.AppCrashStore;
import com.hypermax.home.task.AppInitializer;
import com.hypermax.libhook.utils.api.DeviceHelper;
import com.hypermax.log.LogManager;
import com.hypermax.log.XposedLogLoader;
import com.hypermax.provision.fragment.PermissionSettingsFragment;
import com.hypermax.utils.DeviceInfoBuilder;
import com.hypermax.utils.FrameworkStatusManager;
import com.hypermax.utils.LSPosedScopeHelper;
import com.hypermax.utils.ScopeManager;
import com.hypermax.utils.XposedActivateHelper;

import fan.provision.OobeUtils;
import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

public class Application extends fan.app.Application
    implements XposedServiceHelper.OnServiceListener {

    private static final String TAG = "Application";
    public static volatile boolean isModuleActivated = false;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(com.hypermax.utils.LanguageHelper.wrapContext(base));
        // 最早的可执行时机：在任何 Activity 与业务任务之前开始版本水印校验
        VersionGuardManager.install(this);
        if (!com.hypermax.libhook.provider.HomeDockGlassProvider.isProcess(this)) AppInitializer.attach(this);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        if (com.hypermax.libhook.provider.HomeDockGlassProvider.isProcess(this)) return;
        // 应用启动阶段，预热非 UI 任务（如 Shell、语言包、权限检查）
        if (!DeviceHelper.System.isVersionListed()) return;
        Os4Appearance.register(this);
        GlassPopupBridge.install(new GlassPopupBridgeImpl());
        AppInitializer.initOnAppCreate(this);
        com.hypermax.home.runtime.HomeConfigRootClient.start(this);
        syncHookAvailabilityIfUnlocked();
        FrameworkStatusManager.init();

        initLogsWhenUnlocked();
        setupCrashHandler();
    }

    private void initLogsWhenUnlocked() {
        // Direct Boot preference queries can start this process before the
        // credential-protected log database and LSPosed copies are accessible.
        UserManager users = getSystemService(UserManager.class);
        if (!users.isUserUnlocked()) {
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    unregisterReceiver(this);
                    initLogs();
                }
            };
            registerReceiver(receiver, new IntentFilter(Intent.ACTION_USER_UNLOCKED));
            if (!users.isUserUnlocked()) return;
            // Unlock happened between the first check and registration.
            unregisterReceiver(receiver);
        }
        initLogs();
    }

    private void initLogs() {
        LogManager.init(
            this,
            DeviceInfoBuilder::build,
            () -> XposedLogLoader.syncLogsToDatabaseSync(this)
        );
    }


    @Override
    public void onServiceBind(@NonNull XposedService service) {
        synchronized (this) {
            setModuleActivated(true);
            PrefsBridge.setRemotePrefs(service.getRemotePreferences(PrefsBridge.REMOTE_PREFS_GROUP));
            syncHookAvailabilityIfUnlocked();
            FrameworkStatusManager.onServiceBound(service);
            AndroidLog.d(TAG, "XposedService connected: " + describeFrameworkStatus());
            ScopeManager.setService(service);
            LSPosedScopeHelper.reloadScope();
            refreshHomePageBanner();
        }
    }

    @Override
    public void onServiceDied(@NonNull XposedService service) {
        AndroidLog.e(TAG, "XposedService died.");
        synchronized (this) {
            setModuleActivated(false);
            PrefsBridge.setRemotePrefs(null);
            FrameworkStatusManager.onServiceDied();
            ScopeManager.clearService();
            refreshHomePageBanner();
        }
    }

    private static void setModuleActivated(boolean activated) {
        isModuleActivated = activated;
        PermissionSettingsFragment.isModuleActive = activated;
        XposedActivateHelper.onActivationChanged();
    }

    private static void refreshHomePageBanner() {
        HomePageBannerManager.invalidateCache();
        HomePageBannerManager.requestRefresh();
    }

    private void syncHookAvailabilityIfUnlocked() {
        UserManager users = getSystemService(UserManager.class);
        if (users == null || users.isUserUnlocked()) OobeUtils.syncHookAvailability(this);
    }

    @NonNull
    private static String describeFrameworkStatus() {
        FrameworkStatusManager.Status status = FrameworkStatusManager.getCurrentStatus();
        String sb = valueOrUnknown(status.getFrameworkName()) +
            " v" +
            valueOrUnknown(status.getFrameworkVersion()) +
            " (API " +
            (status.getFrameworkApiVersion() >= 0 ? status.getFrameworkApiVersion() : "Unknown") +
            ")";
        return sb;
    }

    @NonNull
    private static String valueOrUnknown(String value) {
        return value == null || value.isEmpty() ? "Unknown" : value;
    }

    private void setupCrashHandler() {
        final Thread.UncaughtExceptionHandler defaultHandler = Thread.getDefaultUncaughtExceptionHandler();

        Thread.setDefaultUncaughtExceptionHandler((thread, ex) -> {
            AppCrashStore.persist(getApplicationContext(), ex);
            AndroidLog.e("Crash", "App crash captured", ex);

            if (defaultHandler != null) {
                defaultHandler.uncaughtException(thread, ex);
            } else {
                killProcess(Process.myPid());
                System.exit(1);
            }
        });
    }
}
