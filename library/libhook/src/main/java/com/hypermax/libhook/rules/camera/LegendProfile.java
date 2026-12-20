// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.rules.camera;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.hardware.DisplayLuts;
import android.hardware.LutProperties;
import android.renderscript.Allocation;
import android.renderscript.Element;
import android.renderscript.RenderScript;
import android.renderscript.ScriptIntrinsic3DLUT;
import android.renderscript.Type;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

// Xiaomi's Leica plugin selects the preview profile for snapshots when styleTrans is off.
final class LegendProfile {
    static final String M10R = "leica_filter_param_m10r_preview.bin";
    static final String M9 = "leica_filter_param_m9_preview.bin";
    private static final int EDGE = 17, SIZE = EDGE * EDGE * EDGE;
    private final byte[] data;
    private final int tables;
    private final Band[] common;
    private record Band(int start, int end, int index, Band[] colors) {}

    LegendProfile(InputStream input) throws IOException {
        data = input.readAllBytes();
        var buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int scenes = buf.getChar();
        buf.position(buf.position() + scenes * 2);
        int directory = buf.getChar();
        tables = buf.getChar();
        if (buf.getChar() != EDGE || !"common".equals(new String(data, directory, 6, java.nio.charset.StandardCharsets.US_ASCII)))
            throw new IOException("Unsupported Leica profile");
        buf.position(directory + 64); // fixed-width scene name
        common = readBands(buf, true);
    }

    private Band[] readBands(ByteBuffer buf, boolean lux) throws IOException {
        var bands = new Band[buf.getChar()];
        for (int i = 0; i < bands.length; i++) {
            int start = buf.getChar(), end = buf.getChar();
            if (lux) bands[i] = new Band(start, end, -1, readBands(buf, false));
            else {
                int offset = tables + buf.getChar() * SIZE * 3;
                if (offset + SIZE * 3 > data.length) throw new IOException("Truncated Leica table");
                bands[i] = new Band(start, end, offset, null);
            }
        }
        return bands;
    }

    byte[] select(float lux, int cct) {
        return sample(common, lux, cct);
    }

    private byte[] sample(Band[] bands, float value, int cct) {
        int i = 0;
        while (i + 1 < bands.length && value > bands[i].end) i++;
        Band band = bands[i];
        byte[] rgb = table(band, cct);
        if (i > 0 && value < band.start) {
            Band prev = bands[i - 1];
            float weight = (value - prev.end) / (band.start - prev.end);
            byte[] left = table(prev, cct);
            for (int j = 0; j < rgb.length; j++)
                rgb[j] = (byte) Math.round((left[j] & 255) * (1 - weight) + (rgb[j] & 255) * weight);
        }
        return rgb;
    }

    private byte[] table(Band band, int cct) {
        return band.colors == null ? Arrays.copyOfRange(data, band.index, band.index + SIZE * 3)
            : sample(band.colors, cct, cct);
    }

    // SurfaceFlinger samples in linear light. The camera tables use encoded sRGB on both axes.
    static DisplayLuts preview(byte[] rgb) {
        var space = (ColorSpace.Rgb) ColorSpace.get(ColorSpace.Named.SRGB);
        var encode = space.getOetf();
        var decode = space.getEotf();
        float[] grid = new float[EDGE];
        for (int i = 0; i < EDGE; i++)
            grid[i] = (float) encode.applyAsDouble((double) i / (EDGE - 1)) * (EDGE - 1);
        float[] planes = new float[SIZE * 3];
        for (int i = 0; i < SIZE; i++) {
            float r = grid[i % EDGE], g = grid[i / EDGE % EDGE], b = grid[i / (EDGE * EDGE)];
            int x = Math.min((int) r, EDGE - 2), y = Math.min((int) g, EDGE - 2), z = Math.min((int) b, EDGE - 2);
            int base = 3 * (x + EDGE * (y + EDGE * z));
            for (int channel = 0; channel < 3; channel++) {
                float low = slice(rgb, base + channel, r - x, g - y);
                float high = slice(rgb, base + channel + 3 * EDGE * EDGE, r - x, g - y);
                planes[channel * SIZE + i] = (float) decode.applyAsDouble((low + (high - low) * (b - z)) / 255);
            }
        }
        var luts = new DisplayLuts();
        luts.set(new DisplayLuts.Entry(planes, LutProperties.THREE_DIMENSION, LutProperties.SAMPLING_KEY_RGB));
        return luts;
    }

    private static float slice(byte[] rgb, int base, float x, float y) {
        int next = base + 3 * EDGE;
        float a = (rgb[base] & 255) * (1 - x) + (rgb[base + 3] & 255) * x;
        float b = (rgb[next] & 255) * (1 - x) + (rgb[next + 3] & 255) * x;
        return a + (b - a) * y;
    }

    @SuppressWarnings("deprecation")
    static void apply(Context context, Bitmap bitmap, byte[] rgb) throws IOException {
        if (rgb.length != SIZE * 3) throw new IOException("Invalid Leica cube");
        byte[] rgba = new byte[SIZE * 4];
        for (int i = 0; i < SIZE; i++) {
            System.arraycopy(rgb, i * 3, rgba, i * 4, 3);
            rgba[i * 4 + 3] = -1;
        }
        var rs = RenderScript.createMultiContext(context, RenderScript.ContextType.NORMAL, 0, context.getApplicationInfo().targetSdkVersion);
        try {
            var pixel = Element.RGBA_8888(rs);
            var cube = Allocation.createTyped(rs, new Type.Builder(rs, pixel).setX(EDGE).setY(EDGE).setZ(EDGE).create());
            cube.copyFrom(rgba);
            var lut = ScriptIntrinsic3DLUT.create(rs, pixel);
            lut.setLUT(cube);
            var src = Allocation.createFromBitmap(rs, bitmap, Allocation.MipmapControl.MIPMAP_NONE, Allocation.USAGE_SCRIPT);
            var dest = Allocation.createTyped(rs, src.getType());
            lut.forEach(src, dest);
            dest.copyTo(bitmap);
        } finally {
            rs.destroy();
        }
    }
}
