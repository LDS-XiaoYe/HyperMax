package com.hypermax.settings;

import android.widget.Toast;

import androidx.preference.SwitchPreference;

import com.hypermax.R;
import com.hypermax.utils.DialogHelper;
import com.hypermax.common.base.BasePreferenceFragment;
import com.hypermax.dashboard.Telemetry;

public class PrivacyFragment extends BasePreferenceFragment {
    @Override
    public int getPreferenceScreenResId() {
        return R.xml.prefs_privacy;
    }

    @Override
    public void onResume() {
        super.onResume();
        Telemetry.privacyOpened(requireContext());
    }

    @Override
    public void initPrefs() {
        findPreference("privacy_policy").setOnPreferenceClickListener(pref -> {
            DialogHelper.showMessage(requireContext(), getString(R.string.privacy_policy_title),
                getString(R.string.privacy_policy_body), true);
            return true;
        });
        SwitchPreference usage = findPreference("usage_consent");
        usage.setChecked(Telemetry.enabled(requireContext()));
        usage.setOnPreferenceChangeListener((pref, value) -> {
            boolean saved = Telemetry.changeSharing(requireContext(), (boolean) value);
            if (!saved) Toast.makeText(requireContext(), R.string.usage_error, Toast.LENGTH_SHORT).show();
            return saved;
        });
    }
}
