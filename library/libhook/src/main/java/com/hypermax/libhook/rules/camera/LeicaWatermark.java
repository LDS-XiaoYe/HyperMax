// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.rules.camera;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.media.ExifInterface;
import android.util.Xml;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

final class LeicaWatermark {
    private static final Pattern SUBIMAGE = Pattern.compile("<subimage\\b[^>]*>");

    // Xiaomi stores the removable watermark's backing image in unrotated sensor coordinates.
    static Rect locate(Bitmap image, InputStream jpeg) throws IOException, XmlPullParserException {
        byte[] xmp = new ExifInterface(jpeg).getAttributeBytes("Xmp");
        if (xmp == null) return null;
        var tag = SUBIMAGE.matcher(new String(xmp, StandardCharsets.UTF_8)
            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\""));
        if (!tag.find()) return null;
        var parser = Xml.newPullParser();
        parser.setInput(new StringReader(tag.group()));
        parser.nextTag();
        int x = attr(parser, "paddingx"), y = attr(parser, "paddingy");
        int w = attr(parser, "width"), h = attr(parser, "height");
        int width = image.getWidth(), height = image.getHeight();
        Rect region = switch (attr(parser, "rotation")) {
            case 0 -> new Rect(x, y, x + w, y + h);
            case 90 -> new Rect(width - y - h, x, width - y, x + w);
            case 180 -> new Rect(width - x - w, height - y - h, width - x, height - y);
            case 270 -> new Rect(y, height - x - w, y + h, height - x);
            default -> null;
        };
        if (region == null || region.isEmpty() || !new Rect(0, 0, width, height).contains(region)) return null;

        // The subimage also contains transparent space and text. Copy only the circular red badge.
        Rect badge = new Rect();
        int count = 0;
        int[] row = new int[region.width()];
        for (int j = region.top; j < region.bottom; j++) {
            image.getPixels(row, 0, row.length, region.left, j, row.length, 1);
            for (int i = 0; i < row.length; i++) {
                int p = row[i];
                if (Color.red(p) > 165 && Color.green(p) < 75 && Color.blue(p) < 90) {
                    badge.union(region.left + i, j, region.left + i + 1, j + 1);
                    count++;
                }
            }
        }
        int diameter = Math.max(badge.width(), badge.height());
        if (diameter == 0 || Math.abs(badge.width() - badge.height()) > diameter / 10
            || count < 0.45f * diameter * diameter || count > 0.82f * diameter * diameter) return null;
        return badge;
    }

    private static int attr(XmlPullParser parser, String name) {
        String value = parser.getAttributeValue(null, name);
        return value == null ? 0 : Integer.parseInt(value);
    }

    static void restore(Bitmap original, Bitmap mono, Rect badge) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new BitmapShader(original, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        new Canvas(mono).drawCircle(badge.exactCenterX(), badge.exactCenterY(),
            Math.max(badge.width(), badge.height()) / 2f, paint);
    }
}
