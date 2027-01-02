// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.app;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Resources;
import android.os.Bundle;
import android.os.Process;

import com.hchen.database.HookBase;
import com.hypermax.common.utils.AppSettingsStore;
import com.hypermax.common.utils.PrefsBridge;
import com.hypermax.common.utils.api.ProjectApi;
import com.hypermax.libhook.R;
import com.hypermax.libhook.base.BaseHook;
import com.hypermax.libhook.base.BaseLoad;
import com.hypermax.libhook.utils.hookapi.tool.AppsTool;

import java.util.ArrayList;
import java.util.List;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

@HookBase(targetPackage = "com.android.settings", minOSVersion = 4.0F, maxOSVersion = 4.0F)
public final class SettingsApp extends BaseLoad {
    @Override protected boolean needsModuleResources() {
        return false; // Inject only when an entry is requested.
    }

    @Override public void onPackageLoaded() {
        initHook(new SettingsEntry());
    }

    private static final class SettingsEntry extends BaseHook {
        private int position;
        private int style;

        @Override public void init() {
            Class<?> settings = findClassIfExists("com.android.settings.MiuiSettings");
            if (settings == null) return;
            var update = findMethodExactIfExists(settings, "updateHeaderList", List.class);
            if (update == null) return;
            hookMethod(update, new IMethodHook() {
                @Override @SuppressWarnings("unchecked")
                public void after(HookParam param) {
                    if (!(param.getArgs()[0] instanceof List<?> headers) || headers.isEmpty()) return;
                    position = PrefsBridge.getStringAsInt(AppSettingsStore.PREF_ICON, 0);
                    style = PrefsBridge.getStringAsInt(AppSettingsStore.PREF_ICON_MODE, 0);
                    if (position < 1 || position > 3) return;
                    Activity activity = (Activity) param.getThisObject();
                    addEntry((List<Object>) headers, AppsTool.getModuleRes(activity), position, style);
                }
            });

            // MiuiSettings caches the list across resumes. Request its normal rebuild
            // only when the module's entry has changed since the last build.
            var refresh = findMethodExactIfExists(settings, "isNeedUpdateHeader", boolean.class);
            if (refresh != null) hookMethod(refresh, new IMethodHook() {
                @Override public void after(HookParam param) {
                    if (position != PrefsBridge.getStringAsInt(AppSettingsStore.PREF_ICON, 0)
                        || (position != 0 && style != PrefsBridge.getStringAsInt(AppSettingsStore.PREF_ICON_MODE, 0))) {
                        param.setResult(true);
                    }
                }
            });
        }

        private static void addEntry(List<Object> headers, Resources res, int position, int style) {
            String anchor = switch (position) {
                case 1 -> "my_device";
                case 2 -> "launcher_settings";
                default -> "app_timer";
            };
            int target = res.getIdentifier(anchor, "id", "com.android.settings");
            int index = switch (position) {
                case 1 -> 0;
                case 2 -> headers.size() / 2;
                default -> headers.size();
            };
            for (int i = 0; i < headers.size(); i++) {
                long id = getLongField(headers.get(i), "id");
                if (id == R.id.hypermax_settings_entry) return;
                if (target != 0 && id == target) index = i + 1;
            }

            Object adjacent = headers.get(Math.max(0, index - 1));
            Object header = newInstance(adjacent.getClass());
            if (header == null) return;
            setLongField(header, "id", R.id.hypermax_settings_entry);
            setIntField(header, "groupId", getIntField(adjacent, "groupId"));
            setIntField(header, "iconRes", style == 1
                ? R.drawable.ic_hypermax_settings_v130 : R.drawable.ic_settings_hypermax_rounded);
            setObjectField(header, "title", res.getString(R.string.library_app_name));
            setObjectField(header, "intent", new Intent(Intent.ACTION_MAIN)
                .setClassName(ProjectApi.mAppModulePkg, "com.hypermax.ui.SplashActivity"));
            Bundle extras = new Bundle();
            extras.putParcelableArrayList("header_user", new ArrayList<>(List.of(Process.myUserHandle())));
            setObjectField(header, "extras", extras);
            headers.add(index, header);
        }
    }
}
