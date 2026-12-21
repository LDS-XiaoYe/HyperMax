// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.m10r;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.ApplicationInfo;
import android.content.res.AssetManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.system.Os;
import android.util.Log;
import java.nio.channels.FileChannel;

public final class RenderProvider extends ContentProvider {
    private static final String TAG = "HM.M10R";
    private static native boolean render(Bitmap bitmap, AssetManager assets, boolean low);

    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String arg, Bundle data) {
        if (!"render".equals(method) || data == null) return Bundle.EMPTY;
        String caller = getCallingPackage();
        if (!"com.android.camera".equals(caller) && !getContext().getPackageName().equals(caller))
            throw new SecurityException("Camera only");
        try {
            ApplicationInfo app = getContext().getPackageManager().getApplicationInfo(caller, 0);
            if ((app.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) == 0
                    && app.uid != getContext().getApplicationInfo().uid)
                throw new SecurityException("System camera required");
            try (var input = data.getParcelable("source", ParcelFileDescriptor.class);
                 var target = data.getParcelable("target", ParcelFileDescriptor.class)) {
                if (input == null || target == null) return Bundle.EMPTY;
                return process(input, target, data.getBoolean("low"));
            }
        } catch (Exception | LinkageError e) {
            Log.e(TAG, "Render failed", e);
            return Bundle.EMPTY;
        }
    }

    // Only one full-size photo and coefficient grid should be resident at a time.
    private synchronized Bundle process(ParcelFileDescriptor input, ParcelFileDescriptor target,
                                       boolean low) throws Exception {
        String dir = getContext().getApplicationInfo().nativeLibraryDir;
        Os.setenv("ADSP_LIBRARY_PATH", dir, true);
        System.loadLibrary("hmclassic");
        try (var source = new ParcelFileDescriptor.AutoCloseInputStream(input)) {
            long size = source.getChannel().size();
            if (size <= 0 || size > 64L*1024*1024) return Bundle.EMPTY;
            var bytes = source.getChannel().map(FileChannel.MapMode.READ_ONLY, 0, size);
            var bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(bytes), (decoder, info, src) -> {
                int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                if (w < 512 || h < 512 || w > 8192 || h > 8192 || (long) w*h > 24000000)
                    throw new IllegalArgumentException("Unsupported resolution");
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
                decoder.setMutableRequired(true);
            });
            try {
                if (bitmap.hasGainmap()) bitmap.setGainmap(null);
                if (!render(bitmap, getContext().getAssets(), low))
                    return Bundle.EMPTY;
                try (var out = new ParcelFileDescriptor.AutoCloseOutputStream(target)) {
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 96, out)) return Bundle.EMPTY;
                }
                Bundle result = new Bundle();
                result.putBoolean("ok", true);
                return result;
            } finally {
                bitmap.recycle();
            }
        }
    }

    @Override public Cursor query(Uri uri, String[] projection, String where, String[] args, String sort) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String where, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String where, String[] args) { throw new UnsupportedOperationException(); }
}
