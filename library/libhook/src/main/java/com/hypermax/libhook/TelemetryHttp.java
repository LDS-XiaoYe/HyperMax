package com.hypermax.libhook;

import android.net.TrafficStats;
import android.os.RemoteException;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;

public final class TelemetryHttp {
    private static final String PAGES = "https://hypermax-telemetry-admin.pages.dev/v1/events";
    private static final String WORKER = "https://hypermax-telemetry.xiaoyecreate.workers.dev/v1/events";

    public static boolean retryable(int status) {
        return status == 0 || status == 500 || status == 502 || status == 503 || status == 504;
    }

    public static int send(ITelemetryRequest request, boolean closing) throws RemoteException {
        int status = post(PAGES, request);
        return !closing && retryable(status) ? post(WORKER, request) : status;
    }

    private static int post(String endpoint, ITelemetryRequest request) throws RemoteException {
        byte[] payload = request.payload();
        if (payload == null) return -1;
        TrafficStats.setThreadStatsTag(0x484D);
        try {
            HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
            try {
                connection.setConnectTimeout(6000);
                connection.setReadTimeout(4000);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("User-Agent", "HyperMax");
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setDoOutput(true);
                connection.setRequestMethod("POST");
                connection.setFixedLengthStreamingMode(payload.length);
                try (var out = connection.getOutputStream()) {
                    if (!request.isCurrent()) return -1;
                    out.write(payload);
                }
                return connection.getResponseCode();
            } finally {
                connection.disconnect();
            }
        } catch (IOException unreachable) {
            return 0;
        } finally {
            TrafficStats.clearThreadStatsTag();
        }
    }
}
