// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.appbase.systemframework;

import com.hypermax.libhook.base.BaseHook;

import java.io.RandomAccessFile;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public final class UmmsVmStat extends BaseHook {
    @Override public void init() {
        Class<?> smi = findClassIfExists("com.android.server.am.SystemMemoryInfo");
        if (smi == null || !(getStaticObjectField(smi, "VS_FIELDS") instanceof Object[] fields)) return;
        byte[][] keys = new byte[fields.length][];
        for (int i = 0; i < fields.length; i++) {
            if (!(getObjectField(fields[i], "keyBytes") instanceof byte[] key) || key.length == 0) return;
            keys[i] = key;
        }

        // Both readers call this under mProcFileLock before parsing the same snapshot.
        findAndHookMethod(smi, "readFully", RandomAccessFile.class, byte[].class, new IMethodHook() {
            @Override public void after(HookParam param) {
                if (!(param.getResult() instanceof Integer size) || size <= 0) return;
                Object owner = getStaticObjectField(smi, "sInstance");
                if (owner == null || !(param.getArgs()[1] instanceof byte[] buf)
                        || buf != getObjectField(owner, "mVmstatBuf")) return;
                if (getObjectField(owner, "mVmStatOffsets") instanceof int[] offsets
                        && offsets.length == keys.length) {
                    VmStatIndex.refresh(buf, size, keys, offsets);
                }
            }
        });
    }
}
