// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.hooker;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.FileProvider;
import androidx.lifecycle.ViewModelProvider;
import androidx.preference.Preference;
import androidx.preference.TwoStatePreference;

import com.hypermax.core.R;
import com.hypermax.dashboard.DashboardFragment;
import com.hypermax.libhook.rules.camera.M10rPackage;

import java.io.IOException;

public class CameraPaletteFragment extends DashboardFragment {
    private TwoStatePreference legendary;
    private boolean offerDownload;
    private Preference action, uninstall;
    private M10rDownload download;
    private final ActivityResultLauncher<Intent> permission = registerForActivityResult(
        new ActivityResultContracts.StartActivityForResult(), result -> {
            if (requireContext().getPackageManager().canRequestPackageInstalls()) install();
        });
    private final ActivityResultLauncher<Intent> replacePackage = registerForActivityResult(
        new ActivityResultContracts.StartActivityForResult(), result -> {
            if (installed() == null) install();
        });

    @Override public int getPreferenceScreenResId() {
        return R.xml.palette_camera;
    }

    @Override public void initPrefs() {
        download = new ViewModelProvider(this).get(M10rDownload.class);
        legendary = findPreference("prefs_key_camera_legendary_moment");
        action = findPreference("m10r_download");
        uninstall = findPreference("m10r_uninstall");
        legendary.setOnPreferenceChangeListener((pref, enabled) -> {
            action.setVisible((boolean) enabled && offerDownload);
            return true;
        });
        action.setOnPreferenceClickListener(pref -> {
            download.start(requireContext().getCacheDir());
            recordScreenUsage();
            return true;
        });
        uninstall.setOnPreferenceClickListener(pref -> {
            launch(uninstallIntent(), null);
            recordScreenUsage();
            return true;
        });
    }

    @Override public void onViewCreated(View view, Bundle state) {
        super.onViewCreated(view, state);
        download.progress.observe(getViewLifecycleOwner(), progress -> {
            if (isResumed() && progress != null) showProgress(progress);
        });
    }

    @Override public void onResume() {
        super.onResume();
        var context = requireContext();
        var pkg = installed();
        uninstall.setVisible(pkg != null);
        if (pkg != null) uninstall.setSummary(getString(R.string.m10r_installed, pkg.versionName));

        boolean current = pkg != null && pkg.getLongVersionCode() >= M10rDownload.VERSION
            && M10rPackage.isRelease(context.getPackageManager());
        if (current) M10rDownload.apk(context.getCacheDir()).delete();
        offerDownload = !current && hasPreview();
        action.setVisible(legendary.isChecked() && offerDownload);
        action.setTitle(pkg == null ? R.string.m10r_download : R.string.m10r_update);
        showProgress(download.progress.getValue());
    }

    private void showProgress(Integer percent) {
        boolean busy = percent != null && percent >= 0 && percent < 100;
        action.setSelectable(!busy);
        uninstall.setSelectable(!busy);
        if (busy) {
            action.setSummary(getString(R.string.m10r_progress, percent));
            return;
        }
        action.setSummary(R.string.m10r_download_desc);
        if (percent == null) return;
        download.progress.setValue(null);
        if (percent < 0) Toast.makeText(requireContext(), R.string.m10r_unavailable, Toast.LENGTH_LONG).show();
        else if (action.isVisible()) install();
    }

    private PackageInfo installed() {
        try {
            return requireContext().getPackageManager().getPackageInfo(M10rPackage.NAME, 0);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private boolean hasPreview() {
        try (var profile = requireContext().getAssets().open("leica_filter_param_m10r_preview.bin")) {
            return true;
        } catch (IOException missingProfile) {
            return false;
        }
    }

    private Intent uninstallIntent() {
        return new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + M10rPackage.NAME))
            .putExtra(Intent.EXTRA_RETURN_RESULT, true);
    }

    private void install() {
        var context = requireContext();
        var pm = context.getPackageManager();
        var apk = M10rDownload.apk(context.getCacheDir());
        if (!apk.isFile()) {
            Toast.makeText(context, R.string.m10r_unavailable, Toast.LENGTH_LONG).show();
            return;
        }
        if (!pm.canRequestPackageInstalls()) {
            launch(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + context.getPackageName())), permission);
        } else if (installed() != null && !M10rPackage.isRelease(pm)) {
            if (M10rPackage.isTrusted(pm, context.getAssets())) launch(uninstallIntent(), replacePackage);
            else Toast.makeText(context, R.string.m10r_wrong_signature, Toast.LENGTH_LONG).show();
        } else {
            var uri = FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", apk);
            launch(new Intent(Intent.ACTION_INSTALL_PACKAGE, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null);
        }
    }

    private void launch(Intent intent, ActivityResultLauncher<Intent> launcher) {
        try {
            if (launcher == null) startActivity(intent);
            else launcher.launch(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(requireContext(), R.string.m10r_installer_error, Toast.LENGTH_LONG).show();
        }
    }
}
