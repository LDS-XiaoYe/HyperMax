// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.rules.camera;

import com.hypermax.common.utils.api.ProjectApi;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.graphics.ImageDecoder;
import android.graphics.ColorSpace;
import android.provider.MediaStore;
import android.widget.TextView;
import java.io.IOException;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Bundle;
import android.net.Uri;
import android.os.Binder;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import java.util.function.BooleanSupplier;
import android.util.Log;
import com.hypermax.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.EzXposed;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;

public final class LocalMonopan extends BaseHook {
    private static final String TAG = "HyperMax.Legend";
    private Class<?> monoLoader, legendLoader, processor;

    @Override protected boolean useDexKit() { return true; }

    private Class<?> owner(String key, String marker) {
        return optionalMember(key, bridge -> {
            var method = bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                .usingStrings(marker))).singleOrNull();
            return method == null ? null : method.getDeclaredClass();
        });
    }

    @Override protected boolean initDexKit() {
        monoLoader = owner("M3MonoLoader", "start download algorithm_monopan");
        legendLoader = owner("M3LegendLoader", "start download legend_mode");
        processor = owner("M3LocalProcessor", "[processM3] success ");
        return monoLoader != null && legendLoader != null && processor != null;
    }
    @Override public void init() {
        var service = findClassIfExists(CameraMonopan.SERVICE);
        if (service != null) {
            var bind = findMethodExactIfExists(service, "onBind", Intent.class);
            if (bind != null) hookMethod(bind, new IMethodHook() {
                @Override public void before(HookParam param) {
                    Intent intent = (Intent) param.getArgs()[0];
                    if (!CameraMonopan.ACTION.equals(intent.getAction())) return;
                    var context = (android.app.Service) param.getThisObject();
                    param.setResult(new Binder(CameraMonopan.ACTION) {
                        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                            throws RemoteException {
                            if (code != FIRST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags);
                            data.enforceInterface(CameraMonopan.ACTION);
                            String[] packages = context.getPackageManager().getPackagesForUid(getCallingUid());
                            if (packages == null || !Arrays.asList(packages).contains("com.android.camera"))
                                throw new SecurityException("Camera only");
                            Uri uri = data.readTypedObject(Uri.CREATOR);
                            if (uri == null || !"content".equals(uri.getScheme()) || !"media".equals(uri.getAuthority()))
                                throw new SecurityException("Expected MediaStore image");
                            long token = clearCallingIdentity();
                            try {
                                boolean saved;
                                Rect badge = new Rect();
                                try (var fd = data.readTypedObject(ParcelFileDescriptor.CREATOR)) {
                                    String film = data.readString();
                                    byte[] lut = !"M3".equals(film) && data.dataAvail() > 0 ? data.createByteArray() : null;
                                    saved = fd != null && ("M3".equals(film) || "M9".equals(film) || ("M10R".equals(film) && lut != null))
                                        && process(context.getContentResolver(), uri, false, () -> true, fd, film, lut, badge);
                                } catch (IOException e) {
                                    saved = false;
                                }
                                reply.writeNoException();
                                reply.writeBoolean(saved);
                                if (!badge.isEmpty()) reply.writeTypedObject(badge, 0);
                                return true;
                            } finally {
                                restoreCallingIdentity(token);
                            }
                        }
                    });
                }
            });
        }
        var editor = findClassIfExists("com.miui.gallery.editor.photo.app.PhotoEditor");
        if (editor == null) return;
        var create = findMethodExactIfExists(editor, "onCreate", Bundle.class);
        if (create == null) return;
        hookMethod(create, new IMethodHook() {
            @Override public void after(HookParam param) {
                Activity activity = (Activity) param.getThisObject();
                if (!ProjectApi.mAppModulePkg.equals(activity.getCallingPackage())) return;
                Intent request = activity.getIntent();
                String mode = request.getStringExtra("com.hypermax.M3");
                if (!"test".equals(mode) && !"render".equals(mode)) return;
                if (param.getArgs()[0] != null) {
                    activity.finish();
                    return;
                }
                TextView progress = new TextView(activity);
                progress.setClickable(true);
                progress.setBackgroundColor(Color.BLACK);
                progress.setTextColor(Color.WHITE);
                progress.setGravity(android.view.Gravity.CENTER);
                progress.setText(request.getStringExtra("progress"));
                activity.addContentView(progress, new android.view.ViewGroup.LayoutParams(-1, -1));
                new Thread(() -> run(activity, "test".equals(mode)), TAG).start();
            }
        });
    }

    private void run(Activity activity, boolean test) {
        var request = activity.getIntent();
        var clip = request.getClipData();
        Uri uri = clip == null ? null : clip.getItemAt(0).getUri();
        boolean success = uri != null && (test || !uri.equals(request.getData()))
            && process(activity.getContentResolver(), uri, test, () -> !activity.isFinishing() && !activity.isDestroyed(), null, "M3", null, null);
        activity.runOnUiThread(() -> {
            if (activity.isDestroyed() || activity.isFinishing()) return;
            activity.setResult(Activity.RESULT_OK, new Intent().putExtra("m3_pass", success));
            activity.finish();
        });
    }

    private synchronized boolean process(ContentResolver resolver, Uri uri, boolean test, BooleanSupplier active, ParcelFileDescriptor target, String film, byte[] lut, Rect badge) {
        Bitmap input = null, output = null;
        try {
            var source = ImageDecoder.createSource(resolver, uri);
            input = ImageDecoder.decodeBitmap(source, (decoder, info, src) -> {
                var size = info.getSize();
                int w = size.getWidth(), h = size.getHeight();
                double scale = Math.min(1, Math.sqrt(13000000.0 / w / h));
                decoder.setTargetSize((int) (w * scale), (int) (h * scale));
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                decoder.setMutableRequired(true);
            });
            if (input.getConfig() != Bitmap.Config.ARGB_8888) {
                Bitmap rgb = input.copy(Bitmap.Config.ARGB_8888, true);
                input.recycle();
                input = rgb;
            }
            if (lut != null) {
                LegendProfile.apply(EzXposed.getAppContext(), input, lut);
                Log.i(TAG, film + " local color applied");
            }
            if ("M3".equals(film) && badge != null) {
                try (var stream = resolver.openInputStream(uri)) {
                    Rect area = LeicaWatermark.locate(input, stream);
                    if (area != null) badge.set(area);
                } catch (IOException | org.xmlpull.v1.XmlPullParserException | NumberFormatException e) {
                    Log.w(TAG, "Unreadable watermark metadata", e);
                }
            }
            output = render(input, film);
            if (output != null && output != input && active.getAsBoolean()
                && (!test || verifyChart(output))) {
                if ("M9".equals(film) && lut == null && output.sameAs(input)) {
                    Log.w(TAG, "M9 output unchanged, keeping original");
                    return false;
                }
                if (badge != null && !badge.isEmpty()) {
                    if (!output.isMutable()) {
                        Bitmap mutable = output.copy(Bitmap.Config.ARGB_8888, true);
                        output.recycle();
                        output = mutable;
                    }
                    LeicaWatermark.restore(input, output, badge);
                    Log.i(TAG, "M3 Leica badge restored " + badge);
                }
                if (target != null) {
                    try (var stream = new ParcelFileDescriptor.AutoCloseOutputStream(target)) {
                        return output.compress(Bitmap.CompressFormat.JPEG, 96, stream);
                    }
                }
                save(resolver, output, test);
                return true;
            }
        } catch (Exception | LinkageError error) {
            Log.e(TAG, "Render failed", error);
        } finally {
            if (output != null && output != input) output.recycle();
            if (input != null) input.recycle();
        }
        return false;
    }

    private static boolean verifyChart(Bitmap output) {
        int min = 255, max = 0, chroma = 0;
        for (int i = 1; i < 8; i += 2) {
            int p = output.getPixel(output.getWidth() * i / 8, output.getHeight() / 2);
            min = Math.min(min, Color.green(p));
            max = Math.max(max, Color.green(p));
            chroma = Math.max(chroma, Math.max(Math.abs(Color.red(p) - Color.green(p)),
                Math.abs(Color.blue(p) - Color.green(p))));
        }
        Log.i(TAG, "Chart range=" + (max - min) + " chroma=" + chroma);
        return max - min > 12 && chroma < 8;
    }

    private static void save(ContentResolver resolver, Bitmap output, boolean test) throws IOException {
        var values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, "M3_" + System.currentTimeMillis() + ".jpg");
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/HyperMax");
        values.put(MediaStore.Images.Media.IS_PENDING, 1);
        var uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new IOException("Unable to create JPEG");
        boolean published = false;
        try {
            try (var stream = resolver.openOutputStream(uri)) {
                if (!output.compress(Bitmap.CompressFormat.JPEG, 96, stream)) throw new IOException("JPEG failed");
            }
            if (test) {
                try (var stream = resolver.openInputStream(uri)) {
                    Bitmap jpeg = BitmapFactory.decodeStream(stream);
                    if (jpeg == null) throw new IOException("Cannot read test JPEG");
                    boolean valid = verifyChart(jpeg);
                    jpeg.recycle();
                    if (!valid) throw new IOException("Invalid M3 JPEG");
                }
                Log.i(TAG, "Test JPEG verified, discarding pending copy");
                return;
            }
            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING, 0);
            if (resolver.update(uri, values, null, null) != 1) throw new IOException("Unable to publish JPEG");
            published = true;
        } finally {
            if (!published) resolver.delete(uri, null, null);
        }
    }
    private static Method method(Class<?> type, Class<?> result, Class<?>... args)
        throws NoSuchMethodException {
        var matches = Arrays.stream(type.getDeclaredMethods()).filter(m ->
            m.getReturnType() == result && Arrays.equals(m.getParameterTypes(), args)).toList();
        if (matches.size() != 1) throw new NoSuchMethodException(type.getName());
        return matches.get(0);
    }

    private static Method download(Class<?> loader) throws ReflectiveOperationException {
        var instance = Arrays.stream(loader.getDeclaredFields()).filter(f ->
            Modifier.isStatic(f.getModifiers()) && f.getType() == loader).toList();
        if (instance.size() != 1) throw new NoSuchFieldException(loader.getName());
        var start = method(loader, void.class);
        var directory = method(loader, String.class);
        start.invoke(instance.get(0).get(null));
        return directory;
    }

    private Bitmap render(Bitmap bitmap, String film) throws ReflectiveOperationException, InterruptedException {
        var mono = download(monoLoader);
        var legend = download(legendLoader);
        long deadline = android.os.SystemClock.elapsedRealtime() + 60000;
        while (android.text.TextUtils.isEmpty((String) mono.invoke(null))
            || android.text.TextUtils.isEmpty((String) legend.invoke(null))) {
            if (android.os.SystemClock.elapsedRealtime() >= deadline) return null;
            Thread.sleep(300);
        }
        var init = method(processor, boolean.class, byte[].class);
        var apply = method(processor, Bitmap.class, Bitmap.class);
        var release = method(processor, void.class);
        // Xiaomi local processor IDs: M3 uses nativeProcessGray, M9 and M10-R use nativeProcessRgb.
        var instance = processor.getConstructor(int.class).newInstance(switch (film) {
            case "M3" -> 1;
            case "M9" -> 2;
            case "M10R" -> 3;
            default -> throw new IllegalArgumentException(film);
        });
        try {
            if (!Boolean.TRUE.equals(init.invoke(instance, (Object) null))) return null;
            return (Bitmap) apply.invoke(instance, bitmap);
        } finally {
            release.invoke(instance);
        }
    }
}
