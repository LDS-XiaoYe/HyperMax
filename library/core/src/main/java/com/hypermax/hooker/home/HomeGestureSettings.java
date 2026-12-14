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
package com.hypermax.hooker.home;

import static com.hypermax.libhook.utils.api.DeviceHelper.Miui.isPad;

import androidx.preference.PreferenceCategory;
import androidx.preference.SwitchPreference;

import com.hypermax.core.R;
import com.hypermax.dashboard.DashboardFragment;

import java.util.Objects;

import fan.preference.DropDownPreference;

public class HomeGestureSettings extends DashboardFragment {

    SwitchPreference mGestureEnable;
    DropDownPreference mBackGestureHaptic;
    PreferenceCategory mGestureActions;

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.home_gesture;
    }

    @Override
    public void initPrefs() {
        mGestureEnable = findPreference("prefs_key_home_gesture_enable");
        mBackGestureHaptic = findPreference("prefs_key_home_gesture_back_haptic");
        mGestureActions = findPreference("prefs_key_home_gesture_actions");

        boolean gesturesEnabled = getSharedPreferences().getBoolean(mGestureEnable.getKey(), false);

        if (mGestureActions != null) {
            mGestureActions.setVisible(gesturesEnabled);
        }

        mGestureEnable.setOnPreferenceChangeListener(
            (v, newValue) -> {
                if (mGestureActions != null) {
                    mGestureActions.setVisible((Boolean) newValue);
                }
                return true;
            }
        );

        if (mBackGestureHaptic != null && !isPad()) {
            mBackGestureHaptic.setOnPreferenceChangeListener((preference, newValue) -> {
                updateBackGestureHapticSummary((String) newValue);
                return true;
            });
        }
        HomeOS4AdaptationGate.apply(getPreferenceScreen(), getPreferenceScreenResId());
    }

    private void updateBackGestureHapticSummary(String value) {
        if (mBackGestureHaptic == null) {
            return;
        }
        if (Objects.equals(value, "1")) {
            mBackGestureHaptic.setSummary(R.string.home_gesture_back_haptic_enhanced_tips);
        } else if (Objects.equals(value, "2")) {
            mBackGestureHaptic.setSummary("");
        } else {
            mBackGestureHaptic.setSummary(R.string.home_gesture_back_haptic_default_tips);
        }
    }
}
