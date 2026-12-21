// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.hooker;

import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.hypermax.utils.ThreadUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URL;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import javax.net.ssl.HttpsURLConnection;

public final class M10rDownload extends ViewModel {
    static final int VERSION = 2;
    private static final String URL_APK =
        "https://github.com/LDS-XiaoYe/HyperMax/releases/download/m10r-v1.1/HyperMax-M10R.apk";
    private static final long SIZE = 74920872L;
    // Pin the exact signed release, including its manifest, certificate and both models.
    private static final String SHA256 = "5d7b1db7fef1ec9fabb4ca103a9647c1dc6d618505b790fb38b206839a9b1000";

    final MutableLiveData<Integer> progress = new MutableLiveData<>();
    private volatile boolean cancelled;

    static File apk(File cache) {
        return new File(cache, "m10r/HyperMax-M10R.apk");
    }

    void start(File cache) {
        if (progress.getValue() != null) return;
        progress.setValue(0);
        ThreadUtils.postOnBackgroundThread(() -> {
            try {
                File target = apk(cache);
                synchronized (M10rDownload.class) {
                    if (!cancelled && !verified(target)) download(target);
                }
                progress.postValue(100);
            } catch (IOException | NoSuchAlgorithmException e) {
                progress.postValue(-1);
            }
        });
    }

    private void download(File target) throws IOException, NoSuchAlgorithmException {
        File dir = target.getParentFile();
        dir.mkdirs();
        File temp = new File(dir, "m10r-" + VERSION + ".part");
        long offset = temp.length();
        if (offset >= SIZE) offset = 0;
        var connection = (HttpsURLConnection) new URL(URL_APK).openConnection();
        try {
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            connection.setRequestProperty("Accept-Encoding", "identity");
            if (offset > 0) {
                progress.postValue((int) (offset * 99 / SIZE));
                connection.setRequestProperty("Range", "bytes=" + offset + "-");
            }
            int status = connection.getResponseCode();
            if (status == 200) {
                offset = 0; // A server that ignores Range sent a complete replacement.
            } else if (status != 206 || !("bytes " + offset + "-" + (SIZE - 1) + "/" + SIZE)
                    .equals(connection.getHeaderField("Content-Range"))) {
                throw new IOException("Unexpected release response " + status);
            }
            try (var input = connection.getInputStream(); var out = new FileOutputStream(temp, offset > 0)) {
                byte[] buffer = new byte[65536];
                long total = offset;
                int previous = (int) (offset * 99 / SIZE);
                for (int n; (n = input.read(buffer)) != -1;) {
                    total += n;
                    if (cancelled || total > SIZE) throw new IOException("Download interrupted");
                    out.write(buffer, 0, n);
                    int percent = (int) (total * 99 / SIZE);
                    if (percent != previous) {
                        previous = percent;
                        progress.postValue(percent);
                    }
                }
                if (total != SIZE) throw new IOException("Incomplete download");
            }
            if (!verified(temp)) {
                temp.delete();
                throw new IOException("Model APK hash mismatch");
            }
            if (!temp.renameTo(target)) throw new IOException("Cannot save model APK");
        } finally {
            connection.disconnect();
        }
    }

    private static boolean verified(File apk) throws IOException, NoSuchAlgorithmException {
        if (apk.length() != SIZE) return false;
        var digest = MessageDigest.getInstance("SHA-256");
        try (var input = new DigestInputStream(new FileInputStream(apk), digest)) {
            input.transferTo(java.io.OutputStream.nullOutputStream());
        }
        return SHA256.equals(java.util.HexFormat.of().formatHex(digest.digest()));
    }

    @Override protected void onCleared() {
        cancelled = true;
    }
}
