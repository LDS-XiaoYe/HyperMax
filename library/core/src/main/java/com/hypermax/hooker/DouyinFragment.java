// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.hooker;

import com.hypermax.core.R;
import com.hypermax.dashboard.DashboardFragment;

public class DouyinFragment extends DashboardFragment {
    @Override public void initPrefs() {
        String key = "prefs_key_douyin_navigation";
        String swipeKey = "prefs_key_douyin_single_swipe_home";
        updateOptions(getSharedPreferences().getString(key, "0"), getSharedPreferences().getBoolean(swipeKey, false));
        findPreference(key).setOnPreferenceChangeListener((pref, value) -> {
            updateOptions((String) value, getSharedPreferences().getBoolean(swipeKey, false));
            return true;
        });
        findPreference(swipeKey).setOnPreferenceChangeListener((pref, value) -> {
            updateOptions(getSharedPreferences().getString(key, "0"), (boolean) value);
            return true;
        });
    }

    private void updateOptions(String mode, boolean swipeHome) {
        findPreference("prefs_key_douyin_single_swipe_home").setVisible("2".equals(mode));
        findPreference("prefs_key_douyin_reveal_duration").setVisible("2".equals(mode) && swipeHome);
        findPreference("prefs_key_douyin_hide_live_bar").setVisible("3".equals(mode));
    }

    @Override public int getPreferenceScreenResId() {
        return R.xml.douyin;
    }
}
