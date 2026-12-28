// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.hooker;

import com.hypermax.core.R;
import com.hypermax.dashboard.DashboardFragment;

public class DouyinFragment extends DashboardFragment {
    @Override public void initPrefs() {
        String key = "prefs_key_douyin_navigation";
        var live = findPreference("prefs_key_douyin_hide_live_bar");
        live.setVisible("3".equals(getSharedPreferences().getString(key, "0")));
        findPreference(key).setOnPreferenceChangeListener((pref, value) -> {
            live.setVisible("3".equals(value));
            return true;
        });
    }

    @Override public int getPreferenceScreenResId() {
        return R.xml.douyin;
    }
}
