package com.hypermax.libhook.appbase.systemframework;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.RemoteException;

import com.hypermax.common.utils.api.ProjectApi;
import com.hypermax.libhook.ITelemetryRequest;
import com.hypermax.libhook.TelemetryHttp;
import com.hypermax.libhook.base.BaseHook;

import java.util.concurrent.Executors;

import io.github.libxposed.api.XposedInterface;

/** Only the installed module can submit events. The caller cannot choose a URL. */
public final class TelemetryTransport extends BaseHook {
    private static final String CONTEXT_KEY = "TelemetryTransport.systemContext";

    @Override
    public void init() {
        Context restored = getHotReloadRuntimeState(CONTEXT_KEY, Context.class);
        if (restored != null) {
            register(restored);
            return;
        }
        chainAllMethods("com.android.server.policy.PhoneWindowManager", "init", new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                Object result = chain.proceed();
                try {
                    register((Context) getObjectField(chain.getThisObject(), "mContext"));
                } catch (RuntimeException ignored) {
                    // Telemetry must never interfere with system startup.
                }
                return result;
            }
        });
    }

    private void register(Context context) {
        var worker = Executors.newSingleThreadExecutor();
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (!ITelemetryRequest.ACTION.equals(intent.getAction())
                        || !ProjectApi.mAppModulePkg.equals(getSentFromPackage())) return;
                try {
                    if (getSentFromUid() != context.getPackageManager().getPackageUid(ProjectApi.mAppModulePkg, 0)) return;
                    var extras = intent.getExtras();
                    if (extras == null) return;
                    var request = ITelemetryRequest.Stub.asInterface(extras.getBinder("request"));
                    if (request == null) return;
                    boolean closing = extras.getBoolean("closing");
                    worker.execute(() -> {
                        try {
                            request.complete(TelemetryHttp.send(request, closing));
                        } catch (RemoteException | RuntimeException ignored) {
                            // The UI process may have exited.
                        }
                    });
                } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
                    // Ignore unavailable senders or malformed requests.
                }
            }
        };
        context.registerReceiver(receiver, new IntentFilter(ITelemetryRequest.ACTION), Context.RECEIVER_EXPORTED);
        putHotReloadRuntimeState(CONTEXT_KEY, context);
        registerReceiverHotReloadCleanup(context, receiver);
        registerHotReloadCleanup(worker::shutdownNow);
    }
}
