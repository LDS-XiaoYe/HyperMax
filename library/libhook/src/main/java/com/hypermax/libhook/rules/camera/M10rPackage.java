// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.rules.camera;

import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.util.Base64;

import java.io.IOException;

public final class M10rPackage {
    public static final String NAME = "com.hypermax.m10r";
    private static final byte[] RELEASE = Base64.decode("pJxf+r8VlvTcrQN6GoLQdZKde6iamt7P3v6ru5R5afM=", Base64.DEFAULT);

    private M10rPackage() {}

    public static boolean isRelease(PackageManager pm) {
        return pm.hasSigningCertificate(NAME, RELEASE, PackageManager.CERT_INPUT_SHA256);
    }

    public static boolean isTrusted(PackageManager pm, AssetManager moduleAssets) {
        if (isRelease(pm)) return true;
        // Only local debug builds include the developer's test certificate.
        try (var pin = moduleAssets.open("m10r.cert")) {
            return pm.hasSigningCertificate(NAME, pin.readAllBytes(), PackageManager.CERT_INPUT_SHA256);
        } catch (IOException missingDebugPin) {
            return false;
        }
    }
}
