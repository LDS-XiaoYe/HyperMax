package com.hypermax.dashboard;

import android.app.BroadcastOptions;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.os.Bundle;
import android.os.Build;

import com.hypermax.core.R;
import com.hypermax.libhook.ITelemetryRequest;
import com.hypermax.libhook.TelemetryHttp;
import com.hypermax.libhook.utils.api.DeviceHelper;

import org.json.JSONObject;

import java.io.File;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Only UI actions enter here. Never store consent or the ID in hook/backup preferences. */
public final class Telemetry {
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final Map<Integer, String> screens = Map.ofEntries(
        Map.entry(R.xml.home_layout, "layout"), Map.entry(R.xml.home_dock, "dock"),
        Map.entry(R.xml.home_animation, "animation"), Map.entry(R.xml.home_folder, "folder"),
        Map.entry(R.xml.home_drawer, "drawer"), Map.entry(R.xml.home_widget, "widget"),
        Map.entry(R.xml.home_gesture, "gesture"), Map.entry(R.xml.home_recent, "recent"),
        Map.entry(R.xml.home_title_new, "icons"), Map.entry(R.xml.home_other_new, "other"),
        Map.entry(R.xml.douyin, "douyin"),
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
            boolean closing = "sharing_off".equals(feature);
            int status = viaFramework(app, payload, consent, closing);
            if (consent == generation && (status == -1 || TelemetryHttp.retryable(status))) {
                status = TelemetryHttp.send(new Request(payload, consent), closing);
            }
            if (status == 204) attempts.put(feature, new Attempt(minute, dayEnd));
        } catch (Exception ignored) {
            // Best effort. Retry only on a later interaction, never persist a queue.
        }
    }

    private static final class Request extends ITelemetryRequest.Stub {
        final byte[] data;
        final int consent;
        final CountDownLatch started = new CountDownLatch(1);
        final CompletableFuture<Integer> result = new CompletableFuture<>();

        Request(byte[] data, int consent) {
            this.data = data;
            this.consent = consent;
        }

        @Override public boolean isCurrent() {
            started.countDown();
            return consent == generation && !result.isDone();
        }

        @Override public byte[] payload() {
            return isCurrent() ? data : null;
        }

        @Override public void complete(int status) {
            result.complete(status);
        }
    }

    private static int viaFramework(Context app, byte[] payload, int consent, boolean closing) throws InterruptedException {
        Request request = new Request(payload, consent);
        Bundle extras = new Bundle();
        extras.putBinder("request", request);
        Intent intent = new Intent(ITelemetryRequest.ACTION).setPackage("android")
            .putExtras(extras).putExtra("closing", closing);
        try {
            if (consent != generation || app.getSystemService(ConnectivityManager.class).getActiveNetwork() == null) return -1;
            app.sendBroadcast(intent, null, BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle());
            // Don't wait for HTTP timeouts when the framework scope isn't loaded.
            if (!request.started.await(2, TimeUnit.SECONDS)) return -1;
            return request.result.completeOnTimeout(-1, closing ? 12 : 24, TimeUnit.SECONDS).join();
        } catch (RuntimeException unavailable) {
            return -1;
        } finally {
            request.complete(-1);
        }
    }
}
