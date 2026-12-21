// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.rules.camera;

import android.app.Activity;
import android.hardware.camera2.CaptureResult;
import android.os.Build;
import android.os.SystemClock;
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
import android.graphics.Rect;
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
    private record Shot(String film, byte[] lut, boolean low) {
        Shot(String film, byte[] lut) { this(film, lut, false); }
    }
    private volatile Shot currentShot = new Shot(null, null);
    private Method saveExif, setExifBytes;
    private Method saved, thumbnail, update, moduleInit, filmMode;
    private volatile WeakReference<Object> updater = new WeakReference<>(null);

    @Override protected boolean useDexKit() { return true; }

    @Override protected boolean initDexKit() {
        saveExif = optionalMember("LegendExifSave", bridge -> bridge.findMethod(FindMethod.create().matcher(
            MethodMatcher.create().usingStrings("Failed to save new file. Original file is stored in ")
                .paramCount(0).returnType(void.class))).singleOrNull());
        if (saveExif != null) {
            setExifBytes = optionalMember("LegendExifBytes", bridge -> bridge.findMethod(FindMethod.create().matcher(
                MethodMatcher.create().declaredClass(saveExif.getDeclaringClass().getName())
                    .paramTypes(String.class, byte[].class).returnType(void.class))).singleOrNull());
        }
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
        var pending = new LruCache<String, Shot>(32);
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
                Shot preview = currentShot;
                byte[] lut = java.util.Objects.equals(film, preview.film) ? preview.lut : null;
                if ("M3".equals(film) || "M9".equals(film) || ("M10R".equals(film) && lut != null)) {
                    pending.put(name, "M10R".equals(film) ? preview : new Shot(film, lut));
                    Log.d(TAG, film + " shutter");
                } else pending.remove(name);
            }
        });
        hookMethod(saved, new IMethodHook() {
            @Override public void after(HookParam param) {
                Object[] args = param.getArgs();
                if ((boolean) args[1] || (boolean) args[4] || !(args[0] instanceof Uri uri) || !(args[2] instanceof String name)) return;
                Shot shot = pending.remove(name);
                if (shot == null) return;
                String film = shot.film;
                Log.d(TAG, film + " photo saved");
                Context context = EzXposed.getAppContext();
                worker.execute(() -> {
                    if ("M10R".equals(film)) {
                        try {
                            if (hasModelPack(context)) {
                                replace(context, uri, name, shot, (source, target) -> {
                                    renderClassic(context, source, target, shot.low);
                                    return null;
                                });
                                return;
                            }
                        } catch (RemoteException | IOException | RuntimeException e) {
                            Log.w(TAG, "M10-R render failed, keeping original", e);
                            return;
                        }
                    }
                    var intent = new Intent(ACTION).setClassName("com.miui.mediaeditor", SERVICE);
                    var connection = new ServiceConnection() {
                        @Override public void onServiceConnected(ComponentName component, IBinder binder) {
                            try {
                                if (!ACTION.equals(binder.getInterfaceDescriptor())) {
                                    Log.w(TAG, "Enable HyperMax in the editor scope");
                                    return;
                                }
                                replace(context, uri, name, shot,
                                    (source, target) -> renderEditor(binder, uri, target, shot));
                            } catch (RemoteException | IOException | RuntimeException e) {
                                Log.w(TAG, film + " service failed", e);
                            } finally {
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

    private static final String MODEL_AUTHORITY = "com.hypermax.m10r.render";

    private static boolean hasModelPack(Context context) {
        var pm = context.getPackageManager();
        var provider = pm.resolveContentProvider(MODEL_AUTHORITY, 0);
        if (provider == null) return false;
        if (!M10rPackage.NAME.equals(provider.packageName) ||
            !M10rPackage.isTrusted(pm, EzXposed.getModuleRes().getAssets()))
            throw new SecurityException("Untrusted M10-R model pack");
        return true;
    }

    private static void renderClassic(Context context, File original, ParcelFileDescriptor target, boolean low)
            throws IOException, RemoteException {
        try (var client = context.getContentResolver().acquireUnstableContentProviderClient(MODEL_AUTHORITY);
             var input = ParcelFileDescriptor.open(original, ParcelFileDescriptor.MODE_READ_ONLY)) {
            if (client == null) throw new IOException("Model pack unavailable");
            var args = new android.os.Bundle();
            args.putParcelable("source", input);
            args.putParcelable("target", target);
            args.putBoolean("low", low);
            var result = client.call("render", null, args);
            if (result == null || !result.getBoolean("ok")) throw new IOException("Model rejected render");
            Log.i(TAG, "M10-R model=" + (low ? "low" : "high"));
        }
    }

    private interface Renderer {
        Rect render(File original, ParcelFileDescriptor target) throws IOException, RemoteException;
    }

    private static Rect renderEditor(IBinder binder, Uri uri, ParcelFileDescriptor fd, Shot shot)
            throws RemoteException, IOException {
        String film = shot.film;
        var data = Parcel.obtain();
        var reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(ACTION);
            data.writeTypedObject(uri, 0);
            data.writeTypedObject(fd, 0);
            data.writeString(film);
            if (!"M3".equals(film)) data.writeByteArray(shot.lut);
            if (!binder.transact(IBinder.FIRST_CALL_TRANSACTION, data, reply, 0)) throw new IOException("Editor rejected render");
            reply.readException();
            if (!reply.readBoolean()) throw new IOException("Editor rejected render");
            if ("M3".equals(film) && reply.dataAvail() > 0) return reply.readTypedObject(Rect.CREATOR);
            return null;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private void replace(Context context, Uri uri, String name, Shot shot, Renderer renderer)
        throws IOException, RemoteException {
        String film = shot.film;
        File original;
        try (var cursor = context.getContentResolver().query(uri, new String[]{"_data"}, null, null, null)) {
            if (cursor == null || !cursor.moveToFirst()) return;
            original = new File(cursor.getString(0));
        }
        if (!original.getName().equalsIgnoreCase(name + ".jpg")) return;
        long modified = original.lastModified(), length = original.length();
        Rect badge = null;
        File temp = File.createTempFile(".hm-legend-", ".jpg", original.getParentFile());
        try {
            try (var fd = ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_WRITE_ONLY)) {
                badge = renderer.render(original, fd);
            }
            var source = new ExifInterface(original.getPath());
            var result = new ExifInterface(temp.getPath());
            for (String tag : new String[]{"Make", "Model", "DateTime", "DateTimeOriginal", "DateTimeDigitized",
                "ExposureTime", "FNumber", "ISOSpeedRatings", "FocalLength", "LensModel", "WhiteBalance"}) {
                String value = source.getAttribute(tag);
                if (value != null) result.setAttribute(tag, value);
            }
            result.saveAttributes();
            // Android's EXIF writer discards Xiaomi's private tags. Write legendmode last,
            // before publishing the JPEG, so Gallery can index its native Leica badge.
            if (setExifBytes != null) {
                try {
                    var exif = saveExif.getDeclaringClass().getConstructor(String.class).newInstance(temp.getPath());
                    if ("M10R".equals(film)) {
                        // V1 legendmode only supports M9 and M3. Xiaomi V2 uses a big-endian MakerNote.
                        var note = java.nio.ByteBuffer.allocate(48);
                        note.put("Xiaomi".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).put((byte) 0).put((byte) 1);
                        note.putShort((short) 0x4d4d).putShort((short) 3);
                        // MomentVersion, MomentType (Leica), MomentSubMode (M10-R).
                        int[] values = {2, 1, 3};
                        for (int i = 0; i < values.length; i++) {
                            note.putShort((short) (0x30 + i)).putShort((short) 4).putInt(1).putInt(values[i]);
                        }
                        setExifBytes.invoke(exif, "MakerNote", note.array());
                    } else {
                        setExifBytes.invoke(exif, "legendmode", new byte[]{(byte) ("M3".equals(film) ? 2 : 1)});
                    }
                    saveExif.invoke(exif);
                } catch (ReflectiveOperationException e) {
                    Log.w(TAG, "Cannot write Leica moment metadata", e);
                }
            }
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
                if ("M3".equals(film)) verifyMonochrome(check, badge, options.inSampleSize);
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

    private static void verifyMonochrome(android.graphics.Bitmap check, Rect badge, int sample) throws IOException {
        // Allow one sampled JPEG block for chroma bleed along the edge of the red badge.
        if (badge != null) badge.inset(-sample, -sample);
        for (int y = 0; y < check.getHeight(); y++) for (int x = 0; x < check.getWidth(); x++) {
            if (badge != null && badge.contains(x * sample, y * sample)) continue;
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

    static String selectedFilm() {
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
            private byte[] classic;
            private LegendProfile profile;
            private CaptureResult.Key<?> luxKey, cctKey;
            private volatile long nextSample;

            void sample(CaptureResult result) {
                Shot shot = currentShot;
                boolean classic = "M10R".equals(shot.film);
                if (!classic && (!"M9".equals(shot.film) || profile == null)) return;
                if (SystemClock.elapsedRealtime() < nextSample) return;
                nextSample = SystemClock.elapsedRealtime() + 250;
                try {
                    if (luxKey == null || cctKey == null) {
                        for (var key : result.getKeys()) {
                            switch (key.getName()) {
                                case "org.quic.camera2.statsconfigs.AECLuxIndex" -> luxKey = key;
                                case "org.quic.camera2.statsconfigs.AWBFrameControlCCT" -> cctKey = key;
                            }
                        }
                        if (luxKey == null || cctKey == null) {
                            Log.d(TAG, "Legend using base profile without exposure metadata");
                            nextSample = Long.MAX_VALUE;
                            return;
                        }
                    }
                    if (!(result.get(luxKey) instanceof float[] lux) || lux.length == 0
                        || !(result.get(cctKey) instanceof int[] cct) || cct.length == 0) return;
                    if (classic) {
                        boolean low = lux[0] > 260 && cct[0] > 0 && cct[0] < 4692;
                        if (shot.low != low) EzXposed.getAppContext().getMainExecutor().execute(() -> {
                            if (currentShot == shot) currentShot = new Shot(shot.film, shot.lut, low);
                        });
                        return;
                    }
                    byte[] lut = profile.select(lux[0], cct[0]);
                    if (!Arrays.equals(lut, currentShot.lut)) {
                        EzXposed.getAppContext().getMainExecutor().execute(() -> {
                            if (!"M9".equals(currentShot.film)) return;
                            currentShot = new Shot("M9", lut);
                            apply();
                        });
                    }
                } catch (RuntimeException e) {
                    nextSample = Long.MAX_VALUE;
                    Log.w(TAG, "Legend exposure metadata unavailable", e);
                }
            }

            void attach(Activity owner, String film) {
                int id = owner.getResources().getIdentifier("preview_surface_view", "id", owner.getPackageName());
                if (!(owner.findViewById(id) instanceof SurfaceView surface)) return;
                SurfaceView previous = view.get();
                if (previous != surface) {
                    if (previous != null) previous.getHolder().removeCallback(this);
                    view = new WeakReference<>(surface);
                    surface.getHolder().addCallback(this);
                    mono = false;
                    currentShot = new Shot(null, null);
                }
                set(film);
            }

            void set(String film) {
                if (java.util.Objects.equals(currentShot.film, film)) return;
                boolean m9 = "M9".equals(film), m10 = "M10R".equals(film);
                if ((m9 && profile == null) || (m10 && classic == null)) {
                    String asset = m9 ? LegendProfile.M9 : LegendProfile.M10R;
                    try (var stream = EzXposed.getModuleRes().getAssets().open(asset)) {
                        var loaded = new LegendProfile(stream);
                        // All M10-R preview bands contain the same cube.
                        if (m10) classic = loaded.select(0, 0);
                        else profile = loaded;
                    } catch (IOException | RuntimeException e) {
                        Log.w(TAG, film + " profile unavailable", e);
                    }
                }
                nextSample = 0;
                byte[] lut = m10 ? classic : m9 && profile != null ? profile.select(0, 0) : null;
                mono = "M3".equals(film);
                currentShot = new Shot(film, lut);
                apply();
                Log.d(TAG, "Preview film=" + film + " LUT=" + (lut != null));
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
                    byte[] currentLut = currentShot.lut;
                    if ((profile != null || classic != null) && Build.VERSION.SDK_INT >= 36) {
                        transaction.setLuts(surface.getSurfaceControl(),
                            currentLut == null ? null : LegendProfile.preview(currentLut));
                    }
                    if (radius != null) radius.invoke(transaction, surface.getSurfaceControl(),
                        mono || currentLut != null ? 1f : 0f);
                    transaction.apply();
                } catch (ReflectiveOperationException | RuntimeException e) {
                    Log.w(TAG, "Preview transform unavailable", e);
                }
            }

            @Override public void surfaceCreated(SurfaceHolder holder) {
                if ((mono || currentShot.lut != null) && view.get() != null && view.get().getHolder() == holder) apply();
            }
            @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}
            @Override public void surfaceDestroyed(SurfaceHolder holder) {}
        }
        var preview = new Preview();
        var metadata = findMethodExactIfExists(moduleInit.getDeclaringClass(), "onPreviewMetaDataUpdate", CaptureResult.class);
        if (metadata != null) hookMethod(metadata, new IMethodHook() {
            @Override public void after(HookParam param) {
                if (legendary.isInstance(param.getThisObject()) && param.getArgs()[0] instanceof CaptureResult result)
                    preview.sample(result);
            }
        });
        hookMethod(moduleInit, new IMethodHook() {
            @Override public void after(HookParam param) {
                try {
                    Activity owner = (Activity) activity.invoke(param.getThisObject());
                    String film = legendary.isInstance(param.getThisObject()) ? selectedFilm() : null;
                    if (owner != null) owner.runOnUiThread(() -> preview.attach(owner, film));
                } catch (ReflectiveOperationException e) {
                    Log.w(TAG, "Preview activity unavailable", e);
                }
            }
        });
        hookMethod(filmMode, new IMethodHook() {
            @Override public void after(HookParam param) {
                EzXposed.getAppContext().getMainExecutor().execute(() -> preview.set(selectedFilm()));
            }
        });
    }
}
