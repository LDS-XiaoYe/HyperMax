// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.rules.palette;

import com.hypermax.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.MethodData;

public final class EditorPalette extends BaseHook {
    private Field devices;
    private Method supportsDevice;

    @Override protected boolean useDexKit() { return true; }

    // The filter guide, both filter adapters and the edit action share this array.
    private static MethodData guide(DexKitBridge bridge) {
        return bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
            .usingStrings("photo_filter_v2", "photo_editor_guide_version"))).singleOrNull();
    }

    @Override protected boolean initDexKit() {
        devices = optionalMember("PaletteDevices1", bridge -> {
            MethodData guide = guide(bridge);
            if (guide == null) return null;
            var arrays = guide.getUsingFields().stream().map(it -> it.getField())
                .filter(f -> f.getDescriptor().endsWith(":[Ljava/lang/String;")).toList();
            return arrays.size() == 1 ? arrays.get(0) : null;
        });
        if (devices == null) return false;
        supportsDevice = optionalMember("PaletteCheck1", bridge -> {
            MethodData guide = guide(bridge);
            if (guide == null) return null;
            var checks = guide.getInvokes().stream()
                .filter(m -> m.getDescriptor().endsWith("([Ljava/lang/String;)Z"))
                .filter(m -> m.getUsingFields().stream().anyMatch(f ->
                    f.getField().getDescriptor().equals("Landroid/os/Build;->DEVICE:Ljava/lang/String;")))
                .toList();
            return checks.size() == 1 ? checks.get(0) : null;
        });
        return supportsDevice != null;
    }

    @Override public void init() {
        devices.setAccessible(true);
        hookMethod(supportsDevice, new IMethodHook() {
            @Override public void after(HookParam param) {
                // The same helper checks unrelated capabilities. Only match the exact filter list.
                if (!Boolean.FALSE.equals(param.getResult()) || param.getArgs()[0] == null) return;
                try {
                    if (param.getArgs()[0] == devices.get(null)) param.setResult(true);
                } catch (IllegalAccessException inaccessible) {
                    // Keep the original device check if the list cannot be read.
                }
            }
        });
    }
}
