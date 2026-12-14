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
package com.hypermax.home.safemode;

import static com.hypermax.libhook.utils.api.PropUtils.getProp;

import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.preference.Preference;
import androidx.preference.SwitchPreference;

import com.hypermax.R;
import com.hypermax.common.log.AndroidLog;
import com.hypermax.common.utils.PrefsBridge;
import com.hypermax.dashboard.SettingsPreferenceFragment;
import com.hypermax.home.banner.HomePageBannerManager;
import com.hypermax.libhook.safecrash.CrashScope;
import com.hypermax.libhook.safecrash.SafeModeHandler;
import com.hypermax.utils.AppIconCache;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

public class SafeModeFragment extends SettingsPreferenceFragment implements Preference.OnPreferenceChangeListener {

    public static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";

    private String mPkgList;
    private SwitchPreference mHome;
    private SwitchPreference mSystemUi;

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.prefs_settings_safe_mode;
    }

    @Override
    public void initPrefs() {
        mPkgList = getProp(CrashScope.PROP_SAFE_MODE);
        mHome = findPreference("prefs_key_home_safe_mode_enable");
        mSystemUi = findPreference("prefs_key_system_ui_safe_mode_enable");

        setCheckedState();

        mHome.setOnPreferenceChangeListener(this);
        mSystemUi.setOnPreferenceChangeListener(this);

        setPreference();
    }

    private void setCheckedState() {
        Set<String> pkgSet = new HashSet<>(CrashScope.getCrashingAliases());
        mSystemUi.setChecked(isEnabled("systemui", "system_ui_safe_mode_enable", pkgSet));
        mHome.setChecked(isEnabled("home", "home_safe_mode_enable", pkgSet));
    }

    private boolean isEnabled(String alias, String configKey, Set<String> pkgSet) {
        return pkgSet.contains(alias) || PrefsBridge.getBoolean(configKey, false);
    }

    private void setPreference() {
        if (getContext() == null) {
            return;
        }
        int iconSize = getResources().getDimensionPixelSize(R.dimen.header_icon_size);
        Resources resources = getResources();
        try (XmlResourceParser xml = resources.getXml(R.xml.prefs_settings_safe_mode)) {
            int event = xml.getEventType();
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && "SwitchPreference".equals(xml.getName())) {
                    String key = xml.getAttributeValue(ANDROID_NS, "key");
                    String summary = xml.getAttributeValue(ANDROID_NS, "summary");
                    if (key != null && summary != null) {
                        String name = getPackageName(summary);
                        SwitchPreference preferenceHeader = findPreference(key);
                        if (preferenceHeader != null) {
                            Drawable cachedIcon = AppIconCache.getCached(requireContext(), summary, iconSize);
                            if (cachedIcon != null) {
                                preferenceHeader.setIcon(cachedIcon);
                            } else {
                                AppIconCache.loadIconAsync(requireContext(), summary, iconSize, icon -> {
                                    if (icon != null && isAdded()) {
                                        preferenceHeader.setIcon(icon);
                                    }
                                });
                            }
                            if (!"android".equals(summary) && name != null) preferenceHeader.setTitle(name);
                        }
                    }
                }
                event = xml.next();
            }
        } catch (XmlPullParserException | IOException e) {
            AndroidLog.e("SafeModeFragment", "An error occurred when reading the XML:", e);
        }
    }

    private String getPackageName(String packageName) {
        try {
            return (String) requireContext().getPackageManager()
                    .getApplicationLabel(requireContext().getPackageManager().getApplicationInfo(packageName, 0));
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    @Override
    public boolean onPreferenceChange(@NonNull Preference preference, Object o) {
        String key = null;
        if (preference == mHome) {
            key = "home";
        } else if (preference == mSystemUi) {
            key = "systemui";
        }
        if (key != null) {
            if ((boolean) o) {
                SafeModeHandler.updateCrashProp(key);
            } else {
                SafeModeHandler.removeCrashProp(key);
            }
            mPkgList = getProp(CrashScope.PROP_SAFE_MODE);
            if (HomePageBannerManager.updateSafeModeCache(requireContext())) {
                HomePageBannerManager.requestRefresh();
            } else {
                HomePageBannerManager.invalidateCache();
            }
        }
        return true;
    }
}
