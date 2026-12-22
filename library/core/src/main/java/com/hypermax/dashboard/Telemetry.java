package com.hypermax.dashboard;

import android.content.Context;
import android.net.TrafficStats;
import android.os.Build;

import com.hypermax.core.R;
import com.hypermax.libhook.utils.api.DeviceHelper;

import org.json.JSONObject;

import java.io.File;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Only UI actions enter here. Never store consent or the ID in hook/backup preferences. */
public final class Telemetry {
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final Map<Integer, String> screens = Map.ofEntries(
        Map.entry(R.xml.home_layout, "layout"), Map.entry(R.xml.home_dock, "dock"),
        Map.entry(R.xml.home_animation, "animation"), Map.entry(R.xml.home_folder, "folder"),
        Map.entry(R.xml.home_drawer, "drawer"), Map.entry(R.xml.home_widget, "widget"),
        Map.entry(R.xml.home_gesture, "gesture"), Map.entry(R.xml.home_recent, "recent"),
        Map.entry(R.xml.home_title_new, "icons"), Map.entry(R.xml.home_other_new, "other"),
        Map.entry(R.xml.palette_camera, "camera"), Map.entry(R.xml.palette_editor, "editor")
    );
    private static final Map<String, Long> nextAttempt = new HashMap<>();
    private static volatile int generation;
    private static Boolean enabled;

    private static File marker(Context context) {
        File dir = context.getNoBackupFilesDir();
        return dir == null ? null : new File(dir, "telemetry-v1");
    }

    public static boolean enabled(Context context) {
        if (enabled == null) {
            File file = marker(context);
            enabled = file != null && file.isFile();
        }
        return enabled;
    }

    public static boolean setEnabled(Context context, boolean allow) {
        if (enabled(context) == allow) return true;
        try {
            File file = marker(context);
            if (file == null) return false;
            if (allow) Files.writeString(file.toPath(), UUID.randomUUID().toString());
            else Files.deleteIfExists(file.toPath());
            generation++;
            enabled = allow;
            worker.execute(nextAttempt::clear);
            if (allow) active(context);
            return true;
        } catch (Exception failed) {
            return false;
        }
    }

    public static void active(Context context) {
        record(context, "active");
    }

    static void clicked(Context context, int screen) {
        String feature = screens.get(screen);
        if (feature != null) record(context, feature);
    }

    private static void record(Context context, String feature) {
        if (!fan.provision.OobeUtils.hasAcceptedPrivacy(context) || !enabled(context)) return;
        Context app = context.getApplicationContext();
        int consent = generation;
        worker.execute(() -> {
            long now = System.currentTimeMillis();
            if (consent != generation || now < nextAttempt.getOrDefault(feature, 0L)) return;
            nextAttempt.put(feature, now + 300_000);
            HttpURLConnection connection = null;
            try {
                String id = UUID.fromString(Files.readString(marker(app).toPath())).toString();
                String pkg = app.getPackageName();
                var info = app.getPackageManager().getPackageInfo(pkg, 0);
                JSONObject event = new JSONObject().put("id", id).put("pkg", pkg)
                    .put("version", info.versionName).put("code", info.getLongVersionCode())
                    .put("feature", feature);
                if ("active".equals(feature)) {
                    float os = DeviceHelper.System.getHyperOSVersion();
                    String system = (os > 0 ? "HyperOS " + os + " / " : "") + "Android " + Build.VERSION.RELEASE;
                    if (Build.MODEL.matches("[\\p{L}\\p{N} ._()+/-]{1,64}") && Build.VERSION.RELEASE.matches("[A-Za-z0-9._-]{1,24}"))
                        event.put("model", Build.MODEL).put("system", system);
                }
                byte[] payload = event.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                TrafficStats.setThreadStatsTag(0x484D);
                connection = (HttpURLConnection) new URL(
                    "https://hypermax-telemetry.xiaoyecreate.workers.dev/v1/events").openConnection();
                connection.setConnectTimeout(3000);
                connection.setReadTimeout(4000);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("User-Agent", "HyperMax");
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(payload.length);
                if (consent != generation) return;
                try (var out = connection.getOutputStream()) {
                    if (consent != generation) return;
                    out.write(payload);
                }
                if (connection.getResponseCode() == 204) {
                    long tomorrow = LocalDate.now(ZoneOffset.UTC).plusDays(1)
                        .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
                    nextAttempt.put(feature, tomorrow);
                    nextAttempt.put("active", tomorrow);
                }
            } catch (Exception ignored) {
                // Best effort. Retry only on a later interaction, never persist a queue.
            } finally {
                if (connection != null) connection.disconnect();
                TrafficStats.clearThreadStatsTag();
            }
        });
    }
}
