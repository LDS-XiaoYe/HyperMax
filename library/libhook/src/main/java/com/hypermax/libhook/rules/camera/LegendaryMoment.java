// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.rules.camera;

import android.app.Activity;
import android.os.Bundle;
import com.hypermax.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import java.lang.reflect.Method;
import java.util.List;
import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.MethodDataList;

public final class LegendaryMoment extends BaseHook {
    private List<Method> checks;

    @Override protected boolean useDexKit() { return true; }

    @Override protected boolean initDexKit() {
        checks = optionalMemberList("LegendaryMomentChecks1", LegendaryMoment::findChecks);
        return !checks.isEmpty();
    }

    private static MethodDataList findChecks(DexKitBridge bridge) {
        var entry = bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
            .declaredClass("com.android.camera.features.mode.legendary.LegendaryEnter")
            .name("support").paramCount(0).returnType("boolean"))).singleOrNull();
        if (entry == null) return new MethodDataList();

        // Mode registration and the mode picker both query this feature flag.
        var flag = entry.getInvokes().singleOrNull();
        if (flag == null || !flag.getDescriptor().endsWith("()Z")
            || flag.getDeclaredClassName().startsWith("android.") || flag.getDeclaredClassName().startsWith("java."))
            return new MethodDataList();

        // Some builds override the flag in a per-device subclass.
        var checks = bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
            .name(flag.getName()).paramCount(0).returnType("boolean")));
        checks.removeIf(method -> {
            for (var type = method.getDeclaredClass(); type != null; type = type.getSuperClass()) {
                if (type.getName().equals(flag.getDeclaredClassName())) return false;
            }
            return true;
        });
        return checks;
    }

    @Override public void init() {
        for (Method check : checks) {
            hookMethod(check, new IMethodHook() {
                @Override public void after(HookParam param) {
                    if (Boolean.FALSE.equals(param.getResult())) param.setResult(true);
                }
            });
        }

        // Camera 6.7 uses the encoded manifest label directly in its legacy selector.
        var selector = findClassIfExists("com.android.camera.legend.activity.LegendarySelectedActivity");
        if (selector == null) return;
        var create = findMethodExactIfExists(selector, "onCreate", Bundle.class);
        if (create == null) return;
        hookMethod(create, new IMethodHook() {
            @Override public void after(HookParam param) {
                Activity activity = (Activity) param.getThisObject();
                if (android.text.TextUtils.equals(activity.getTitle(), "!盙望樀拾逨拈")) {
                    activity.setTitle("相机模拟选择");
                }
            }
        });
    }
}
