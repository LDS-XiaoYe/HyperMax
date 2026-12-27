/*
 * This file is part of HyperMax.

 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.

 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.

 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.

 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.hypermax.libhook.utils.api;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import androidx.annotation.Nullable;

import com.hypermax.common.log.AndroidLog;
import com.hypermax.common.utils.PrefsBridge;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class BackupUtils {
    public static final int CREATE_DOCUMENT_CODE = 255774;
    public static final int OPEN_DOCUMENT_CODE = 277451;
    public static final String BACKUP_FILE_NAME = "HyperMax_settings_backup";
    private static final String KEY_ALLOW_HOOK = "prefs_key_allow_hook";
    private static final String KEY_FRAMEWORK_ALLOW_HOOK = "prefs_key_framework_api_allow_hook";
    private static final Set<String> RUNTIME_FRAMEWORK_KEYS = Set.of(
        "prefs_key_framework_check_reason",
        "prefs_key_framework_check_name",
        "prefs_key_framework_check_version",
        "prefs_key_framework_check_version_code",
        "prefs_key_framework_check_api_version",
        "prefs_key_framework_check_detail"
    );

    // 获取备份用的 Intent
    public static Intent getCreateDocumentIntent() {
        @SuppressLint("SimpleDateFormat")
        String backupFileName = BACKUP_FILE_NAME + new SimpleDateFormat("_yyyy-MM-dd-HH:mm:ss").format(new Date());
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, backupFileName);
        return intent;
    }

    // 获取恢复用的 Intent
    public static Intent getOpenDocumentIntent() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        return intent;
    }


    /**
     * 执行备份：强制从物理句柄读取，确保文件不为空
     */
    public static void handleCreateDocument(Context context, @Nullable Uri data) throws IOException, JSONException {
        if (data == null) throw new IOException("Missing document URI");

        // 关键：强制获取物理文件中的所有配置
        Map<String, ?> allEntries = PrefsBridge.getAll();
        AndroidLog.d("Backup", "开始备份，读取到项数: " + allEntries.size());

        try (OutputStream os = context.getContentResolver().openOutputStream(data);
             BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(os))) {

            JSONObject jsonObject = new JSONObject();
            for (Map.Entry<String, ?> entry : allEntries.entrySet()) {
                String key = entry.getKey();
                if (shouldSkipKey(key)) continue;

                Object value = entry.getValue();
                // 针对 StringSet 做特殊 JSON 处理，存为 JSONArray
                if (value instanceof Set) {
                    jsonObject.put(key, new JSONArray((Set<?>) value));
                } else {
                    jsonObject.put(key, value);
                }
            }

            writer.write(jsonObject.toString(4)); // 使用缩进增加可读性
            writer.flush();
        }
    }

    /**
     * 执行恢复：双写到物理和远程
     */
    public static boolean handleReadDocument(Context context, @Nullable Uri data) throws IOException, JSONException {
        if (data == null) throw new IOException("Missing document URI");

        StringBuilder sb = new StringBuilder();
        try (InputStream is = context.getContentResolver().openInputStream(data);
             BufferedReader reader = new BufferedReader(new InputStreamReader(is))) {
            String line;
            while ((line = reader.readLine()) != null) sb.append(line);
        }

        JSONObject jsonObject = new JSONObject(sb.toString());
        Map<String, Object> values = new HashMap<>();
        Iterator<String> keys = jsonObject.keys();

        while (keys.hasNext()) {
            String key = keys.next();
            if (shouldSkipKey(key)) continue;

            Object value = jsonObject.get(key);

            switch (value) {
                case JSONArray jsonArray -> values.put(key, jsonArrayToStringSet(jsonArray));
                case String s -> {
                    if (s.contains("[") && s.contains("]")) {
                        value = s.replace("[", "").replace("]", "").replace(" ", "");
                        String[] array = ((String) value).split(",");
                        List<String> list = Arrays.asList(array);
                        Set<String> stringSet = new HashSet<>(list);
                        values.put(key, stringSet);
                    } else {
                        values.put(key, s);
                    }
                }
                case Boolean b -> values.put(key, b);
                case Integer i -> values.put(key, i);
                case Long l -> values.put(key, l);
                case Double d -> values.put(key, d.floatValue());
                default -> throw new JSONException("Unsupported preference: " + key);
            }
        }
        return PrefsBridge.restoreByApp(values);
    }

    private static boolean shouldSkipKey(String key) {
        return KEY_ALLOW_HOOK.equals(key)
            || KEY_FRAMEWORK_ALLOW_HOOK.equals(key)
            || RUNTIME_FRAMEWORK_KEYS.contains(key);
    }

    private static Set<String> jsonArrayToStringSet(JSONArray jsonArray) throws JSONException {
        Set<String> stringSet = new LinkedHashSet<>();
        for (int i = 0; i < jsonArray.length(); i++) {
            String item = jsonArray.optString(i, null);
            if (item != null) {
                stringSet.add(item);
            }
        }
        return stringSet;
    }
}
