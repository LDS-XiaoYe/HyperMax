// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.hooker;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.provider.MediaStore;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import com.hypermax.core.R;
import com.hypermax.dashboard.DashboardFragment;

public class EditorPaletteFragment extends DashboardFragment {
    private static final int PICK = 300, TEST = 301, RENDER = 302;

    @Override public void initPrefs() {
        findPreference("monopan_render").setOnPreferenceClickListener(pref -> {
            startActivityForResult(new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*"), PICK);
            return true;
        });
        findPreference("monopan_test").setOnPreferenceClickListener(pref -> {
            launch(null);
            return true;
        });
    }

    private void launch(Uri photo) {
        var context = requireContext();
        File file = new File(context.getCacheDir(), "m3/chart.png");
        file.getParentFile().mkdirs();
        try (var stream = new FileOutputStream(file)) {
            Bitmap chart = Bitmap.createBitmap(768, 768, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(chart);
            Paint paint = new Paint();
            int[] colors = {0xffee3020, 0xff20dc45, 0xff2440ec, 0xffffdc20};
            for (int i = 0; i < colors.length; i++) {
                paint.setColor(colors[i]);
                canvas.drawRect(i * 192, 0, (i + 1) * 192, 768, paint);
            }
            chart.compress(Bitmap.CompressFormat.PNG, 100, stream);
            chart.recycle();
        } catch (IOException e) {
            Toast.makeText(context, R.string.monopan_failed, Toast.LENGTH_LONG).show();
            return;
        }
        var uri = FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", file);
        var intent = new Intent(Intent.ACTION_EDIT).setPackage("com.miui.mediaeditor")
            .setDataAndType(uri, "image/png").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .putExtra("com.hypermax.M3", photo == null ? "test" : "render")
            .putExtra("progress", getString(R.string.monopan_progress));
        // Only the test card is opened in the editor. The worker reads the selected URI.
        intent.setClipData(ClipData.newRawUri("M3", photo == null ? uri : photo));
        if (intent.resolveActivity(context.getPackageManager()) != null) startActivityForResult(intent, photo == null ? TEST : RENDER);
        else Toast.makeText(context, R.string.monopan_failed, Toast.LENGTH_LONG).show();
    }

    @Override public void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK && result == Activity.RESULT_OK && data != null && data.getData() != null) {
            launch(data.getData());
        } else if (request == TEST || request == RENDER) Toast.makeText(requireContext(),
            result == Activity.RESULT_OK && data != null && data.getBooleanExtra("m3_pass", false)
                ? (request == TEST ? R.string.monopan_ok : R.string.monopan_saved) : R.string.monopan_failed, Toast.LENGTH_LONG).show();
    }

    @Override public int getPreferenceScreenResId() {
        return R.xml.palette_editor;
    }
}
