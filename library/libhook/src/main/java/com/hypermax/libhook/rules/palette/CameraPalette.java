// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.rules.palette;

import com.hypermax.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import java.lang.reflect.Method;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;

public final class CameraPalette extends BaseHook {
    private Method styleVersion;

    @Override protected boolean useDexKit() { return true; }

    @Override protected boolean initDexKit() {
        styleVersion = optionalMember("PaletteStyleVersion1", bridge -> {
            // Older cameras may have a style version but no palette panel.
            if (bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                .usingStrings("pref_camera_style_edit_panel_type_key", "PALETTE"))).isEmpty()) return null;
            return bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                .usingStrings("camera.feature.styleVersion").paramCount(0).returnType("int")))
                .singleOrNull();
        });
        return styleVersion != null;
    }

    @Override public void init() {
        hookMethod(styleVersion, new IMethodHook() {
            @Override public void after(HookParam param) {
                // Version 2 enables the native editor. Keep mode and lens checks intact.
                if (param.getResult() instanceof Integer version && version < 2) param.setResult(2);
            }
        });
    }
}
