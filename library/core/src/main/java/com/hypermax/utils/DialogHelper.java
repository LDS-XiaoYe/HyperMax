/*
 * This file is part of HyperMax.

 * HyperMax is free software: you can redistribute it and/or modify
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

import static android.os.Process.killProcess;
import static android.os.Process.myPid;
import static com.hypermax.common.log.LogStatusManager.formatLoggerStatus;
import static com.hypermax.common.utils.ShellUtils.checkRootPermission;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.view.View;
import android.widget.EditText;

import java.util.LinkedHashMap;
import java.util.Set;
import java.util.function.Consumer;

import com.hypermax.common.utils.GlassPopupBridge;
import com.hypermax.common.utils.PrefsBridge;
import com.hypermax.common.utils.shell.ShellExec;
import com.hypermax.common.utils.shell.ShellInit;
import com.hypermax.core.R;
import com.hypermax.libhook.utils.hookapi.tool.AppsTool;
import com.hypermax.view.RestartAlertDialog;

import fan.appcompat.app.AlertDialog;

public class DialogHelper {

    public static void showInput(Activity activity, String title, String initial, boolean cancelable, Consumer<String> confirm) {
        if (GlassPopupBridge.showInput(activity, title, initial, cancelable, confirm)) return;

        View view = activity.getLayoutInflater().inflate(R.layout.edit_dialog, null);
        EditText input = view.findViewById(R.id.title);
        input.setText(initial);
        AlertDialog dialog = new AlertDialog.Builder(activity)
            .setTitle(title)
            .setView(view)
            .setCancelable(cancelable)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String text = input.getText().toString();
            if (text.isBlank()) return;
            dialog.dismiss();
            confirm.accept(text);
        }));
        dialog.show();
    }

    public static void showConfirm(Context context, int title, int message, Runnable confirm) {
        if (GlassPopupBridge.showDialog(context, context.getString(title), context.getString(message),
                new String[0], false, context.getString(android.R.string.ok), ignored -> confirm.run())) return;
        new AlertDialog.Builder(context)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> confirm.run())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    public static void showMessage(Context context, String title, String message) {
        showMessage(context, title, message, false);
    }

    public static void showMessage(Context context, String title, String message, boolean dismissible) {
        if (GlassPopupBridge.showNotice(context, title, message, dismissible, () -> {})) return;
        new AlertDialog.Builder(context)
                .setTitle(title)
                .setMessage(message)
                .setCancelable(dismissible)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }


    public static void showPositiveButtonDialog(Activity activity, String title, String message, DialogInterface.OnClickListener onClickListener) {
        new AlertDialog.Builder(activity)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, onClickListener)
                .show();
    }

    public static AlertDialog showXposedActivateDialog(Context context) {
        return new AlertDialog.Builder(context)
                .setCancelable(false)
                .setTitle(R.string.tip)
                .setMessage(R.string.hook_failed)
                .setHapticFeedbackEnabled(true)
                .setPositiveButton(R.string.exit, (dialogInterface, i) -> {
                    if (context instanceof Activity) {
                        ((Activity) context).finishAffinity();
                        killProcess(myPid());
                    }
                })
                .setNegativeButton(R.string.ignore, null)
                .show();
    }

    public static void showCrashReportDialog(Activity activity, View view) {
        AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        builder.setCancelable(true);
        builder.setTitle(R.string.warn);
        builder.setView(view);
        builder.setHapticFeedbackEnabled(true);
        builder.setPositiveButton(R.string.safe_mode_cancel, (dialog, which) -> {
                    ShellExec shellExec = ShellInit.getShell();
                    shellExec.run("setprop persist.service.hyperceiler.crash.report \"\"").sync();
                    activity.finish();
                });
        builder.setNegativeButton(R.string.safe_mode_ok, (dialog, which) -> activity.finish());

        AlertDialog dialog = builder.create();
        dialog.setOnCancelListener(dialogInterface -> activity.finish());
        dialog.show();
    }

    public static void showCrashMsgDialog(Context context, String throwClassName, String throwFileName,
                                          int throwLineNumber, String throwMethodName, String longMsg, String stackTrace) {
        new AlertDialog.Builder(context)
                .setCancelable(false)
                .setTitle(R.string.safe_mode_recorder_title)
                .setMessage(
                        "[" + context.getString(R.string.safe_mode_recorder_file) + "]: " + throwFileName +
                        "\n[" + context.getString(R.string.safe_mode_recorder_class) + "]: " + throwClassName +
                        "\n[" + context.getString(R.string.safe_mode_recorder_method) + "]: " + throwMethodName +
                        "\n[" + context.getString(R.string.safe_mode_recorder_line) + "]: " + throwLineNumber +
                        "\n[" + context.getString(R.string.safe_mode_recorder_msg) + "]: " + longMsg +
                        "\n[" + context.getString(R.string.safe_mode_recorder_st) + "]: " + stackTrace)
                .setHapticFeedbackEnabled(true)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> dialog.dismiss())
                .show();
    }


    public static void showLogServiceWarnDialog(Context context) {
        showMessage(context, context.getString(R.string.warn),
                context.getString(R.string.headtip_notice_dead_logger_errcode, formatLoggerStatus()));
    }

    public static void showSafeModeDialog(Context context, String msg) {
        new AlertDialog.Builder(context)
                .setTitle(R.string.safe_mode_later_title)
                .setMessage(msg)
                .setHapticFeedbackEnabled(true)
                .setCancelable(false)
                .setPositiveButton(R.string.safe_mode_cancel, (dialog, which) -> {
                    ShellInit.getShell().run("setprop persist.service.hyperceiler.crash.report \"\"").sync();
                    PrefsBridge.removeByApp("prefs_key_system_ui_safe_mode_enable");
                    PrefsBridge.removeByApp("prefs_key_home_safe_mode_enable");
                    dialog.dismiss();
                })
                .setNegativeButton(R.string.safe_mode_ok, (dialog, which) -> dialog.dismiss())
                .show();
    }

    public static void showNoRootPermissionDialog(Context context) {
        new AlertDialog.Builder(context)
                .setCancelable(false)
                .setTitle(R.string.tip)
                .setMessage(R.string.root)
                .setHapticFeedbackEnabled(true)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    // Only restart supported app processes. The framework has its own restart flow.
    static LinkedHashMap<String, String> restartTargets(Context context, Set<String> scope) {
        var apps = new LinkedHashMap<String, String>();
        apps.put("com.android.systemui", context.getString(R.string.system_ui));
        apps.put("com.miui.home", context.getString(R.string.mihome));
        apps.put("com.android.settings", context.getString(R.string.system_settings));
        apps.put("com.miui.personalassistant", context.getString(R.string.personal_assistant));
        apps.put("com.android.camera", context.getString(R.string.palette_camera));
        apps.put("com.miui.mediaeditor", context.getString(R.string.palette_editor));
        apps.put("com.ss.android.ugc.aweme", context.getString(R.string.douyin));
        if (scope != null) apps.keySet().retainAll(scope);
        apps.keySet().retainAll(ScopeManager.filterInstalledScopePackages(context, apps.keySet()));
        return apps;
    }

    public static void showRestartDialog(Context context) {
        var apps = restartTargets(context, ScopeManager.peekNormalizedScopeSync());
        if (apps.isEmpty()) {
            android.widget.Toast.makeText(context, R.string.settings_hot_reload_no_scoped_apps,
                android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        String[] names = apps.values().toArray(new String[0]);
        String[] packages = apps.keySet().toArray(new String[0]);
        Consumer<int[]> restart = indices -> {
            if (indices.length == 0) return;
            String[] targets = new String[indices.length];
            for (int i = 0; i < indices.length; i++) targets[i] = packages[indices[i]];
            doRestart(context, targets, false);
        };
        if (!GlassPopupBridge.showDialog(context, context.getString(R.string.hypermax_restart_quick),
            null, names, true, context.getString(R.string.soft_reboot), restart)) {
            new RestartAlertDialog(context, names, restart).show();
        }
    }

    public static void showRestartDialog(Context context, String packageName) {
        String appLabel = PackagesUtils.getAppLabel(context, packageName);
        showRestartDialog(context, false, appLabel, new String[]{packageName});
    }

    public static void showRestartDialog(Context context, String appLabel, String packageName) {
        showRestartDialog(context, false, appLabel, new String[]{packageName});
    }

    public static void showRestartDialog(Context context, String appLabel, String[] packageName) {
        showRestartDialog(context, false, appLabel, packageName);
    }

    public static void showHomeRestartActions(Activity activity) {
        showRestartActions(activity, new String[]{activity.getString(R.string.home_restart_launcher),
                activity.getString(R.string.restart_system_ui), activity.getString(R.string.home_restart_zygote)},
            () -> showRestartDialog(activity, "com.miui.home"),
            () -> showRestartDialog(activity, "com.android.systemui"),
            () -> showRestartZygoteDialog(activity));
    }

    public static void showDouyinRestartActions(Activity activity) {
        showRestartActions(activity, new String[]{activity.getString(R.string.douyin_restart_app),
                activity.getString(R.string.douyin_restart_system_ui)},
            () -> showRestartDialog(activity, activity.getString(R.string.douyin), "com.ss.android.ugc.aweme"),
            () -> showRestartDialog(activity, activity.getString(R.string.system_ui), "com.android.systemui"));
    }

    private static void showRestartActions(Activity activity, String[] choices, Runnable... actions) {
        if (GlassPopupBridge.showDialog(activity, activity.getString(R.string.hypermax_restart_quick),
            null, choices, false, "", indices -> actions[indices[0]].run())) return;
        new AlertDialog.Builder(activity)
            .setTitle(R.string.hypermax_restart_quick)
            .setItems(choices, (dialog, which) -> actions[which].run())
            .setNegativeButton(android.R.string.cancel, null)
            .show();
    }

    public static void showRestartZygoteDialog(Activity activity) {
        Runnable restart = () -> ThreadUtils.postOnBackgroundThread(() -> {
            boolean success = false;
            try {
                if (checkRootPermission() == 0) {
                    success = ShellInit.getShell().run("setprop ctl.restart zygote").sync().isResult();
                }
            } catch (RuntimeException ignored) { /* Report command failure on the UI thread. */ }
            if (!success) ThreadUtils.postOnMainThread(() -> {
                if (!activity.isFinishing() && !activity.isDestroyed()) showAlertDialog(activity, true, true);
            });
        });
        if (GlassPopupBridge.showDialog(activity, activity.getString(R.string.home_restart_zygote),
            activity.getString(R.string.home_restart_zygote_confirm), new String[0], false,
            activity.getString(R.string.soft_reboot), ignored -> restart.run())) return;
        new AlertDialog.Builder(activity)
            .setTitle(R.string.home_restart_zygote)
            .setMessage(R.string.home_restart_zygote_confirm)
            .setHapticFeedbackEnabled(true)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, (dialog, which) ->
                restart.run())
            .show();
    }

    public static void showRestartSystemDialog(Context context) {
        showRestartDialog(context, true, "", new String[]{""});
    }

    public static void showRestartDialog(Context context, boolean isRestartSystem, String appLabel, String[] packageName) {
        String isSystem = context.getResources().getString(R.string.restart_app_desc, appLabel);
        String isOther = context.getResources().getString(R.string.restart_app_desc, " " + appLabel + " ");

        isSystem = isSystem.replace("  ", " ");
        isOther = isOther.replace("  ", " ");

        isSystem = isSystem.replaceAll("^\\s+|\\s+$", "");
        isOther = isOther.replaceAll("^\\s+|\\s+$", "");

        String title = isRestartSystem ? context.getString(R.string.restart_device_title)
            : (context.getString(R.string.soft_reboot) + " " + appLabel).trim();
        if (GlassPopupBridge.showDialog(context, title, isRestartSystem ? isSystem : isOther,
            new String[0], false, context.getString(R.string.soft_reboot),
            ignored -> doRestart(context, packageName, isRestartSystem))) return;

        new AlertDialog.Builder(context)
                .setCancelable(false)
                .setTitle(context.getResources().getString(R.string.soft_reboot) + " " + appLabel)
                .setMessage(isRestartSystem ? isSystem : isOther)
                .setHapticFeedbackEnabled(true)
                .setPositiveButton(android.R.string.ok, (dialog, which) ->
                        doRestart(context, packageName, isRestartSystem)
                )
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    public static void doRestart(Context context, String[] packageName, boolean isRestartSystem) {
        boolean result;
        boolean pid = true;

        if (isRestartSystem) {
            result = ShellInit.getShell().run("reboot").sync().isResult();
        } else {
            if (checkRootPermission() != 0) {
                result = false;
            } else {
                result = AppsTool.killApps(packageName);
                pid = result;
            }
        }

        if (!result) {
            showAlertDialog(context, isRestartSystem, pid);
        }
    }

    public static void showAlertDialog(Context context, boolean isRestartSystem, boolean pid) {
        if (GlassPopupBridge.showNotice(context, context.getString(R.string.tip),
            context.getString(getErrorMessage(isRestartSystem, pid)), () -> {})) return;
        new AlertDialog.Builder(context)
            .setCancelable(false)
            .setTitle(R.string.tip)
            .setMessage(getErrorMessage(isRestartSystem, pid))
            .setHapticFeedbackEnabled(true)
            .setPositiveButton(android.R.string.ok, null)
            .show();
    }

    private static int getErrorMessage(boolean isRestartSystem, boolean pid) {
        if (isRestartSystem) {
            return R.string.reboot_failed;
        } else {
            return pid ? R.string.kill_failed : R.string.pid_failed;
        }
    }
}
