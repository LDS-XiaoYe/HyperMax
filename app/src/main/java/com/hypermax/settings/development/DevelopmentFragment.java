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
package com.hypermax.settings.development;

import static com.hypermax.common.log.LogStatusManager.fixLSPosedLogService;
import static com.hypermax.common.utils.ShellUtils.rootExecCmd;

import android.content.Intent;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.preference.Preference;

import com.hypermax.core.R;
import com.hypermax.dashboard.SettingsPreferenceFragment;
import com.hypermax.libhook.utils.hookapi.dexkit.DexKit;
import com.hypermax.ui.SplashActivity;
import com.hypermax.utils.DialogHelper;
import com.hypermax.utils.ScopeManager;

import fan.provision.OobeUtils;

public class DevelopmentFragment extends SettingsPreferenceFragment implements Preference.OnPreferenceClickListener {

    Preference mCmdR;
    Preference mDeleteAllDexKitCache;
    Preference mFixLsposedLog;
    Preference mClearAppProperties;
    Preference mOobe;

    @Override
    public int getPreferenceScreenResId() {
        return com.hypermax.R.xml.prefs_development;
    }

    @Override
    public void initPrefs() {
        mCmdR = findPreference("prefs_key_development_cmd_r");
        mDeleteAllDexKitCache = findPreference("prefs_key_development_delete_all_dexkit_cache");
        mFixLsposedLog = findPreference("prefs_key_development_fix_lsposed_log");
        mClearAppProperties = findPreference("prefs_key_development_clear_app_properties");
        mOobe = findPreference("prefs_key_development_oobe");

        mCmdR.setOnPreferenceClickListener(this);
        mDeleteAllDexKitCache.setOnPreferenceClickListener(this);
        mFixLsposedLog.setOnPreferenceClickListener(this);
        mClearAppProperties.setOnPreferenceClickListener(this);
        mOobe.setOnPreferenceClickListener(this);
    }

    @Override
    public boolean onPreferenceClick(@NonNull Preference preference) {
        switch (preference.getKey()) {
            case "prefs_key_development_cmd_r" ->
                    showInDialog(command -> showOutDialog(rootExecCmd(command)));
            case "prefs_key_development_delete_all_dexkit_cache" ->
                    DialogHelper.showConfirm(requireContext(), com.hypermax.core.R.string.warn, R.string.delete_all_dexkit_cache_desc, () -> {
                        DexKit.deleteAllCache(requireActivity(), ScopeManager.getScopeSync());
                        Toast.makeText(getActivity(), R.string.delete_all_dexkit_cache_success, Toast.LENGTH_LONG).show();
                    });
            case "prefs_key_development_fix_lsposed_log" -> {
                String fixReturn = fixLSPosedLogService();
                if (fixReturn.equals("SUCCESS")) {
                    Toast.makeText(getActivity(), R.string.success, Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(getActivity(), getString(R.string.failed) + ": " + fixReturn, Toast.LENGTH_LONG).show();
                }
            }
            case "prefs_key_development_clear_app_properties" -> {
                DialogHelper.showConfirm(requireContext(), com.hypermax.core.R.string.warn, R.string.clear_app_properties_desc, () -> {
                    rootExecCmd("resetprop -p --delete persist.hyperceiler.log.level");
                    rootExecCmd("resetprop -p --delete persist.service.hyperceiler.crash.report");
                    rootExecCmd("resetprop -p --delete persist.hyperceiler.crash.report");
                    Toast.makeText(getActivity(), R.string.clear_app_properties_success, Toast.LENGTH_LONG).show();
                });
            }
            case "prefs_key_development_oobe" -> {
                Intent intent = new Intent(requireContext(), SplashActivity.class);
                intent.putExtra(OobeUtils.EXTRA_DEBUG_OOBE, true);
                startActivity(intent);
            }
        }
        return true;
    }

    private void showInDialog(DevelopmentKillFragment.EditDialogCallback callback) {
        DialogHelper.showInput(requireActivity(),
            "# root@" + getString(R.string.app_name) + " > Input", "", false, text -> callback.onInputReceived(text.trim()));
    }

    private void showOutDialog(String show) {
        DialogHelper.showMessage(requireContext(),
            "# root@" + getString(R.string.app_name) + " > Output", show);
    }
}
