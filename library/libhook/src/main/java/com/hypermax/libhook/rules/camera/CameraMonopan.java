// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.rules.camera;

import android.app.Activity;
import android.view.SurfaceControl;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.net.Uri;
import android.os.IBinder;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.media.MediaScannerConnection;
import android.media.ExifInterface;
import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import android.os.RemoteException;
import android.util.Log;
import android.util.LruCache;
import com.hypermax.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.EzXposed;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import java.lang.reflect.Method;
import java.util.concurrent.Executors;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;

public final class CameraMonopan extends BaseHook {
    static final String ACTION = "com.hypermax.legend.RENDER";
    static final String SERVICE = "com.miui.mediaeditor.service.EditorService";
    private static final String TAG = "HyperMax.Legend";
    private Method saved, thumbnail, update, moduleInit, filmMode;
    private volatile WeakReference<Object> updater = new WeakReference<>(null);

    @Override protected boolean useDexKit() { return true; }

    @Override protected boolean initDexKit() {
        moduleInit = optionalMember("M3ModuleInit", bridge -> bridge.findMethod(FindMethod.create().matcher(
            MethodMatcher.create().usingStrings("onCreate: moduleIndex->%d, cameraId->%d@%s")
                .paramCount(0))).singleOrNull());
        filmMode = optionalMember("M3FilmMode", bridge -> bridge.findMethod(FindMethod.create().matcher(
            MethodMatcher.create().usingStrings("mode = ", "M3", "M9", "bokehRequestInfo = "))).singleOrNull());
        saved = optionalMember("M3MediaSaved", bridge -> bridge.findMethod(FindMethod.create().matcher(
            MethodMatcher.create().usingStrings("onMediaSaveCompleted: uri = ", ", preview = ")
                .paramTypes(Uri.class, boolean.class, String.class, int.class, boolean.class)
                .returnType(void.class))).singleOrNull());
        thumbnail = optionalMember("M3Thumb", bridge -> bridge.findMethod(FindMethod.create().matcher(
            MethodMatcher.create().usingStrings("createThumbnailFromUri() , uri = ")
                .paramTypes(Context.class, Uri.class))).singleOrNull());
        update = optionalMember("M3Update", bridge -> bridge.findMethod(FindMethod.create().matcher(
            MethodMatcher.create().usingStrings("setThumbnail mLastUri=").paramCount(4)
                .returnType(void.class))).singleOrNull());
        return saved != null && thumbnail != null && update != null && Arrays.equals(update.getParameterTypes(),
            new Class<?>[]{thumbnail.getReturnType(), boolean.class, boolean.class, boolean.class});
    }

    @Override public void init() {
        var module = findClassIfExists("com.android.camera.features.mode.legendary.LegendaryModule");
        var base = findClassIfExists("com.android.camera.module.Camera2Module");
        if (module == null || base == null) return;
        if (moduleInit != null && filmMode != null) installPreview(module);
        var title = findMethodExactIfExists(base, "generatePhotoTitle");
        if (title == null) return;
        // Snapshot the film at shutter time. Cancelled captures never send a save callback.
        var pending = new LruCache<String, String>(32);
        var worker = Executors.newSingleThreadExecutor();
        hookMethod(update, new IMethodHook() {
            @Override public void after(HookParam param) {
                updater = new WeakReference<>(param.getThisObject());
            }
        });
        hookMethod(title, new IMethodHook() {
            @Override public void after(HookParam param) {
                if (!module.isInstance(param.getThisObject()) || !(param.getResult() instanceof String name)) return;
                String film = selectedFilm();
                if ("M3".equals(film) || "M9".equals(film)) {
                    pending.put(name, film);
                    Log.d(TAG, film + " shutter");
                } else pending.remove(name);
            }
        });
        hookMethod(saved, new IMethodHook() {
            @Override public void after(HookParam param) {
                Object[] args = param.getArgs();
                if ((boolean) args[1] || (boolean) args[4] || !(args[0] instanceof Uri uri) || !(args[2] instanceof String name)) return;
                String film = pending.remove(name);
                if (film == null) return;
                Log.d(TAG, film + " photo saved");
                Context context = EzXposed.getAppContext();
                worker.execute(() -> {
                    var intent = new Intent(ACTION).setClassName("com.miui.mediaeditor", SERVICE);
                    var connection = new ServiceConnection() {
                        @Override public void onServiceConnected(ComponentName component, IBinder binder) {
                            var data = Parcel.obtain();
                            var reply = Parcel.obtain();
                            try {
                                if (!ACTION.equals(binder.getInterfaceDescriptor())) {
                                    Log.w(TAG, "Enable HyperMax in the editor scope");
                                    return;
                                }
                                replace(context, binder, uri, name, film, data, reply);
                            } catch (RemoteException | IOException | RuntimeException e) {
                                Log.w(TAG, film + " service failed", e);
                            } finally {
                                data.recycle();
                                reply.recycle();
                                context.unbindService(this);
                            }
                        }
                        @Override public void onServiceDisconnected(ComponentName component) {}
                        @Override public void onNullBinding(ComponentName component) { context.unbindService(this); }
                    };
                    try {
                        if (!context.bindService(intent, Context.BIND_AUTO_CREATE, worker, connection)) {
                            context.unbindService(connection);
                            Log.w(TAG, "Editor service unavailable");
                        }
                    } catch (SecurityException e) {
                        Log.w(TAG, "Editor binding denied", e);
                    }
                });
            }
        });
    }

    private void replace(Context context, IBinder binder, Uri uri, String name, String film, Parcel data, Parcel reply)
        throws IOException, RemoteException {
        File original;
        try (var cursor = context.getContentResolver().query(uri, new String[]{"_data"}, null, null, null)) {
            if (cursor == null || !cursor.moveToFirst()) return;
            original = new File(cursor.getString(0));
        }
        if (!original.getName().equalsIgnoreCase(name + ".jpg")) return;
        long modified = original.lastModified(), length = original.length();
        File temp = File.createTempFile(".hm-legend-", ".jpg", original.getParentFile());
        try {
            try (var fd = ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_WRITE_ONLY)) {
                data.writeInterfaceToken(ACTION);
                data.writeTypedObject(uri, 0);
                data.writeTypedObject(fd, 0);
                data.writeString(film);
                if (!binder.transact(IBinder.FIRST_CALL_TRANSACTION, data, reply, 0)) return;
                reply.readException();
                if (!reply.readBoolean()) return;
            }
            var source = new ExifInterface(original.getPath());
            var result = new ExifInterface(temp.getPath());
            for (String tag : new String[]{"Make", "Model", "DateTime", "DateTimeOriginal", "DateTimeDigitized",
                "ExposureTime", "FNumber", "ISOSpeedRatings", "FocalLength", "LensModel", "WhiteBalance"}) {
                String value = source.getAttribute(tag);
                if (value != null) result.setAttribute(tag, value);
            }
            result.saveAttributes();
            var options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(original.getPath(), options);
            int w = options.outWidth, h = options.outHeight;
            BitmapFactory.decodeFile(temp.getPath(), options);
            if (!((w == options.outWidth && h == options.outHeight) || (h == options.outWidth && w == options.outHeight)))
                throw new IOException(film + " dimensions changed");
            options.inJustDecodeBounds = false;
            options.inSampleSize = 16;
            var check = BitmapFactory.decodeFile(temp.getPath(), options);
            if (check == null) throw new IOException("Invalid output JPEG");
            try {
                if ("M3".equals(film)) verifyMonochrome(check);
            } finally {
                check.recycle();
            }
            if (original.lastModified() != modified || original.length() != length || !temp.renameTo(original))
                throw new IOException("Original changed or replacement denied");
            Log.i(TAG, film + " replaced original");
            MediaScannerConnection.scanFile(context, new String[]{original.getPath()}, null, (path, scanned) -> {
                if (scanned == null) return;
                try {
                    Object target = updater.get();
                    if (target == null) return;
                    var image = thumbnail.invoke(null, context, scanned);
                    var current = onlyField(target, thumbnail.getReturnType());
                    if (image != null && current != null && uri.equals(onlyField(current, Uri.class))) {
                        update.invoke(target, image, true, false, true);
                        Log.i(TAG, film + " thumbnail refreshed");
                    }
                } catch (ReflectiveOperationException | RuntimeException e) {
                    Log.w(TAG, "Thumbnail refresh failed", e);
                }
            });
        } finally {
            temp.delete();
        }
    }

    private static void verifyMonochrome(android.graphics.Bitmap check) throws IOException {
        for (int y = 0; y < check.getHeight(); y++) for (int x = 0; x < check.getWidth(); x++) {
            int p = check.getPixel(x, y);
            if (Math.abs(Color.red(p) - Color.green(p)) > 4 || Math.abs(Color.blue(p) - Color.green(p)) > 4)
                throw new IOException("M3 output still in color");
        }
    }

    private static Object onlyField(Object owner, Class<?> type) throws IllegalAccessException {
        var fields = Arrays.stream(owner.getClass().getDeclaredFields())
            .filter(field -> field.getType() == type).toList();
        if (fields.size() != 1) return null;
        var field = fields.get(0);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static String selectedFilm() {
        var prefs = EzXposed.getAppContext().getSharedPreferences("camera_settings_simple_mode_local_0", Context.MODE_PRIVATE);
        return prefs.getString("pref_legendary_mode_key", null);
    }

    private void installPreview(Class<?> legendary) {
        var transform = findMethodExactIfExists(SurfaceControl.Transaction.class, "setColorTransform",
            SurfaceControl.class, float[].class, float[].class);
        var radius = findMethodExactIfExists(SurfaceControl.Transaction.class, "setCornerRadius",
            SurfaceControl.class, float.class);
        var activity = findMethodExactIfExists(moduleInit.getDeclaringClass(), "getActivity");
        if (transform == null || activity == null) return;
        class Preview implements SurfaceHolder.Callback {
            private WeakReference<SurfaceView> view = new WeakReference<>(null);
            private boolean mono;

            void attach(Activity owner, boolean enabled) {
                int id = owner.getResources().getIdentifier("preview_surface_view", "id", owner.getPackageName());
                if (!(owner.findViewById(id) instanceof SurfaceView surface)) return;
                if (view.get() != surface) {
                    view = new WeakReference<>(surface);
                    surface.getHolder().addCallback(this);
                    mono = false;
                }
                set(enabled);
            }

            void set(boolean enabled) {
                if (mono == enabled) return;
                mono = enabled;
                apply();
            }

            private void apply() {
                SurfaceView surface = view.get();
                if (surface == null || !surface.getHolder().getSurface().isValid()) return;
                // SurfaceFlinger uses a column-major RGB matrix on the preview layer only.
                float[] matrix = mono
                    ? new float[]{.2126f,.2126f,.2126f, .7152f,.7152f,.7152f, .0722f,.0722f,.0722f}
                    : new float[]{1,0,0, 0,1,0, 0,0,1};
                try (var transaction = new SurfaceControl.Transaction()) {
                    transform.invoke(transaction, surface.getSurfaceControl(), matrix, new float[3]);
                    // Force client composition on devices whose display overlay skips the RGB matrix.
                    if (radius != null) radius.invoke(transaction, surface.getSurfaceControl(), mono ? 1f : 0f);
                    transaction.apply();
                    Log.d(TAG, "M3 preview mono=" + mono);
                } catch (ReflectiveOperationException | RuntimeException e) {
                    Log.w(TAG, "Preview transform unavailable", e);
                }
            }

            @Override public void surfaceCreated(SurfaceHolder holder) {
                if (mono && view.get() != null && view.get().getHolder() == holder) apply();
            }
            @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}
            @Override public void surfaceDestroyed(SurfaceHolder holder) {}
        }
        var preview = new Preview();
        hookMethod(moduleInit, new IMethodHook() {
            @Override public void after(HookParam param) {
                try {
                    Activity owner = (Activity) activity.invoke(param.getThisObject());
                    boolean enabled = legendary.isInstance(param.getThisObject()) && "M3".equals(selectedFilm());
                    if (owner != null) owner.runOnUiThread(() -> preview.attach(owner, enabled));
                } catch (ReflectiveOperationException e) {
                    Log.w(TAG, "Preview activity unavailable", e);
                }
            }
        });
        hookMethod(filmMode, new IMethodHook() {
            @Override public void after(HookParam param) {
                EzXposed.getAppContext().getMainExecutor().execute(() -> preview.set("M3".equals(selectedFilm())));
            }
        });
    }
}
