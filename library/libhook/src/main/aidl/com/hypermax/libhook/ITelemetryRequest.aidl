package com.hypermax.libhook;

interface ITelemetryRequest {
    const String ACTION = "com.hypermax.action.TELEMETRY";
    boolean isCurrent();
    byte[] payload();
    oneway void complete(int status);
}
