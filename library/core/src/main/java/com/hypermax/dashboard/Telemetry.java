package com.hypermax.dashboard;

import android.content.Context;
import android.net.TrafficStats;
import android.os.Build;

import com.hypermax.core.R;
import com.hypermax.libhook.utils.api.DeviceHelper;

import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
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
    private static final String PAGES = "https://hypermax-telemetry-admin.pages.dev/v1/events";
    private static final String WORKER = "https://hypermax-telemetry.xiaoyecreate.workers.dev/v1/events";
    private static final Map<Integer, String> screens = Map.ofEntries(
        Map.entry(R.xml.home_layout, "layout"), Map.entry(R.xml.home_dock, "dock"),
        Map.entry(R.xml.home_animation, "animation"), Map.entry(R.xml.home_folder, "folder"),
        Map.entry(R.xml.home_drawer, "drawer"), Map.entry(R.xml.home_widget, "widget"),
        Map.entry(R.xml.home_gesture, "gesture"), Map.entry(R.xml.home_recent, "recent"),
        Map.entry(R.xml.home_title_new, "icons"), Map.entry(R.xml.home_other_new, "other"),
        Map.entry(R.xml.palette_camera, "camera"), Map.entry(R.xml.palette_editor, "editor")
    );
    private record Attempt(long minute, long retryAt) {}
    private static final Map<String, Attempt> attempts = new HashMap<>();
    private static final ZoneOffset STATS_ZONE = ZoneOffset.ofHours(8);
    private static long dayEnd;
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
            // Never replay a closing event interrupted by process death.
            if (file != null) {
                File[] stale = file.getParentFile().listFiles((dir, name) -> name.startsWith("telemetry-v1.closing-"));
                if (stale != null) for (File pending : stale) pending.delete();
            }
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
            worker.execute(attempts::clear);
            if (allow) active(context);
            return true;
        } catch (Exception failed) {
            return false;
        }
    }

    public static void active(Context context) {
        record(context, "active");
    }

    public static void privacyOpened(Context context) {
        record(context, "privacy");
    }

    public static boolean changeSharing(Context context, boolean allow) {
        if (enabled(context) == allow) return true;
        if (allow) {
            if (!setEnabled(context, true)) return false;
            record(context, "sharing_on");
            return true;
        }
        if (!fan.provision.OobeUtils.hasAcceptedPrivacy(context)) return setEnabled(context, false);
        Context app = context.getApplicationContext();
        File file = marker(app);
        if (file == null) return false;
        // Remove the opt-in marker atomically. A later opt-in owns a different file.
        File closing = new File(file.getParentFile(), file.getName() + ".closing-" + generation);
        if (!file.renameTo(closing)) return false;
        enabled = false;
        int consent = ++generation;
        long minute = System.currentTimeMillis() / 60_000L;
        worker.execute(() -> {
            try {
                send(app, "sharing_off", consent, minute, closing);
            } finally {
                closing.delete();
                attempts.clear();
            }
        });
        return true;
    }

    static boolean tracks(int screen) {
        return screens.containsKey(screen);
    }

    public static void clicked(Context context, int screen) {
        String feature = screens.get(screen);
        if (feature != null) record(context, feature);
    }

    private static void record(Context context, String feature) {
        if (!fan.provision.OobeUtils.hasAcceptedPrivacy(context) || !enabled(context)) return;
        Context app = context.getApplicationContext();
        int consent = generation;
        long minute = System.currentTimeMillis() / 60_000L;
        worker.execute(() -> {
            if (consent != generation) return;
            long now = System.currentTimeMillis();
            if (now >= dayEnd) {
                attempts.clear();
                dayEnd = LocalDate.now(STATS_ZONE).plusDays(1)
                    .atStartOfDay(STATS_ZONE).toInstant().toEpochMilli();
            }
            Attempt previous = attempts.get(feature);
            if (previous == null || now >= previous.retryAt()) {
                send(app, feature, consent, previous == null ? minute : previous.minute());
            }
            // Retry failed categories on return to the home page, only within the same UTC+8 day.
            if ("active".equals(feature)) {
                for (var entry : attempts.entrySet()) {
                    if (System.currentTimeMillis() >= dayEnd || consent != generation) break;
                    Attempt attempt = entry.getValue();
                    if (now >= attempt.retryAt()) send(app, entry.getKey(), consent, attempt.minute());
                }
            }
        });
    }

    private static void send(Context app, String feature, int consent, long minute) {
        send(app, feature, consent, minute, marker(app));
    }

    private static void send(Context app, String feature, int consent, long minute, File file) {
        attempts.put(feature, new Attempt(minute, System.currentTimeMillis() + 300_000));
        try {
            String id = UUID.fromString(Files.readString(file.toPath())).toString();
            String pkg = app.getPackageName();
            var info = app.getPackageManager().getPackageInfo(pkg, 0);
            JSONObject event = new JSONObject().put("id", id).put("pkg", pkg)
                .put("version", info.versionName).put("code", info.getLongVersionCode())
                .put("feature", feature).put("minute", minute);
            if ("active".equals(feature)) {
                float os = DeviceHelper.System.getHyperOSVersion();
                String system = (os > 0 ? "HyperOS " + os + " / " : "") + "Android " + Build.VERSION.RELEASE;
                if (Build.MODEL.matches("[\\p{L}\\p{N} ._()+/-]{1,64}") && Build.VERSION.RELEASE.matches("[A-Za-z0-9._-]{1,24}"))
                    event.put("model", Build.MODEL).put("system", system);
            }
            byte[] payload = event.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            TrafficStats.setThreadStatsTag(0x484D);
            int status;
            try {
                status = post(PAGES, payload, consent);
            } catch (IOException unreachable) {
                status = 0;
            }
            if (!"sharing_off".equals(feature) && (status == 0 || status == 500 || status == 502 || status == 503 || status == 504)) {
                status = post(WORKER, payload, consent);
            }
            if (status == 204) attempts.put(feature, new Attempt(minute, dayEnd));
        } catch (Exception ignored) {
            // Best effort. Retry only on a later interaction, never persist a queue.
        } finally {
            TrafficStats.clearThreadStatsTag();
        }
    }

    private static int post(String endpoint, byte[] payload, int consent) throws IOException {
        if (consent != generation) return -1;
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
        try {
            connection.setConnectTimeout(6000);
            connection.setReadTimeout(4000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("User-Agent", "HyperMax");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(payload.length);
            try (var out = connection.getOutputStream()) {
                if (consent != generation) return -1;
                out.write(payload);
            }
            return connection.getResponseCode();
        } finally {
            connection.disconnect();
        }
    }
}
