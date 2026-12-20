// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.rules.camera;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.BitmapFactory;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Gravity;
import android.graphics.Outline;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.util.Log;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.ArrayList;
import io.github.lingqiqi5211.ezhooktool.xposed.EzXposed;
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
    private Method key;
    private Field selection;

    @Override protected boolean useDexKit() { return true; }

    @Override protected boolean initDexKit() {
        checks = optionalMemberList("LegendaryMomentChecks1", LegendaryMoment::findChecks);
        key = optionalMember("LegendFilmKey", bridge -> bridge.findMethod(FindMethod.create().matcher(
            MethodMatcher.create().usingStrings("pref_legendary_mode_key").name("getKey"))).singleOrNull());
        selection = optionalMember("LegendSelectedFilm", bridge -> {
            var page = bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                .usingStrings("LegendarySelected", "onPageSelected", "M3", "M9").paramTypes(int.class))).singleOrNull();
            if (page == null) return null;
            var fields = page.getUsingFields().stream().map(it -> it.getField())
                .filter(f -> f.getDescriptor().endsWith(":Ljava/lang/String;")).distinct().toList();
            return fields.size() == 1 ? fields.get(0) : null;
        });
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
        var items = key == null ? null : findMethodExactIfExists(key.getDeclaringClass(), "getItems");
        var building = new ThreadLocal<Boolean>();
        if (items != null && selection != null && selection.getDeclaringClass() == selector) {
            selection.setAccessible(true);
            // Only the legacy picker needs another page. Never modify the shared camera list.
            hookMethod(items, new IMethodHook() {
                @Override public void after(HookParam param) {
                    if (building.get() == null || !(param.getResult() instanceof List<?> list) || list.size() != 2) return;
                    var pages = new ArrayList<Object>(list);
                    pages.add(list.get(1));
                    param.setResult(pages);
                    building.set(true);
                }
            });
        }
        hookMethod(create, new IMethodHook() {
            @Override public void before(HookParam param) {
                if (items == null || selection == null) return;
                var assets = EzXposed.getModuleRes().getAssets();
                try (var profile = assets.open(LegendProfile.M10R); var sample = assets.open("legend_m10r.webp")) {
                    building.set(false);
                } catch (IOException ignored) {
                    // Local Xiaomi profile not included in this build.
                }
            }

            @Override public void after(HookParam param) {
                boolean added = Boolean.TRUE.equals(building.get());
                building.remove();
                Activity activity = (Activity) param.getThisObject();
                if (android.text.TextUtils.equals(activity.getTitle(), "!盙望樀拾逨拈")) {
                    activity.setTitle("相机模拟选择");
                }
                if (added) {
                    try {
                        bindClassic(activity);
                    } catch (ReflectiveOperationException | IOException e) {
                        Log.w("HyperMax.Legend", "M10-R picker unavailable", e);
                    }
                }
            }
        });
    }

    private void bindClassic(Activity activity) throws ReflectiveOperationException, IOException {
        var res = activity.getResources();
        String pkg = activity.getPackageName();
        ViewGroup pager = activity.findViewById(res.getIdentifier("selected_viewpager", "id", pkg));
        ViewGroup panel = activity.findViewById(res.getIdentifier("legendary_mode_m3", "id", pkg));
        View apply = activity.findViewById(res.getIdentifier("btn_apply", "id", pkg));
        int example = res.getIdentifier("legendary_selected_example", "id", pkg);
        if (pager == null || panel == null || apply == null || example == 0
            || !(panel.getChildAt(0) instanceof ImageView title)
            || !(panel.getChildAt(1) instanceof ViewGroup scroll)
            || !(scroll.getChildAt(0) instanceof TextView description)) return;
        var current = pager.getClass().getMethod("getCurrentItem");
        var select = pager.getClass().getMethod("setCurrentItem", int.class);
        var heading = new TextView(activity);
        heading.setText("当代经典  Leica M10-R");
        heading.setGravity(Gravity.CENTER);
        heading.setTextColor(android.graphics.Color.WHITE);
        heading.setTextSize(19);
        heading.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        heading.setVisibility(View.GONE);
        panel.addView(heading, 0, new LinearLayout.LayoutParams(-1, title.getLayoutParams().height));
        var caption = new TextView(activity);
        caption.setText("影调柔和、色彩通透、过渡自然，让每一个画面都简约耐看。");
        caption.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, description.getTextSize());
        caption.setTextColor(description.getTextColors());
        caption.setPadding(description.getPaddingLeft(), description.getPaddingTop(), description.getPaddingRight(), 0);
        caption.setVisibility(View.GONE);
        panel.addView(caption, new LinearLayout.LayoutParams(-1, -2));
        try (var stream = EzXposed.getModuleRes().getAssets().open("legend_m10r.webp")) {
            var photo = BitmapFactory.decodeStream(stream);
            pager.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (pager.getChildCount() != 3) return;
                View last = pager.getChildAt(0);
                for (int i = 1; i < pager.getChildCount(); i++) {
                    if (pager.getChildAt(i).getLeft() > last.getLeft()) last = pager.getChildAt(i);
                }
                ImageView sample = last.findViewById(example);
                if (sample == null || sample.getDrawable() instanceof android.graphics.drawable.BitmapDrawable) return;
                sample.setImageBitmap(photo);
                sample.setScaleType(ImageView.ScaleType.FIT_CENTER);
                sample.setLayoutParams(new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
                sample.setOutlineProvider(new ViewOutlineProvider() {
                    @Override public void getOutline(View view, Outline outline) {
                        var bounds = new android.graphics.RectF(sample.getDrawable().getBounds());
                        sample.getImageMatrix().mapRect(bounds);
                        outline.setRoundRect(Math.round(bounds.left), Math.round(bounds.top),
                            Math.round(bounds.right), Math.round(bounds.bottom), 8 * res.getDisplayMetrics().density);
                    }
                });
                sample.setClipToOutline(true);
                sample.setContentDescription("徕卡 M10-R 当代经典");
            });
        }
        // The old picker maps every non-zero page to M3. Keep its native apply and back actions.
        Runnable sync = () -> {
            try {
                boolean classic = (int) current.invoke(pager) == 2;
                if (classic == (heading.getVisibility() == View.VISIBLE)) return;
                title.setVisibility(classic ? View.GONE : View.VISIBLE);
                scroll.setVisibility(classic ? View.GONE : View.VISIBLE);
                heading.setVisibility(classic ? View.VISIBLE : View.GONE);
                caption.setVisibility(classic ? View.VISIBLE : View.GONE);
            } catch (ReflectiveOperationException e) {
                Log.w("HyperMax.Legend", "Cannot read film page", e);
            }
        };
        pager.setOnScrollChangeListener((v, x, y, oldX, oldY) -> sync.run());
        apply.setOnClickListener(v -> {
            try {
                if ((int) current.invoke(pager) == 2) selection.set(activity, "M10R");
                ((View.OnClickListener) activity).onClick(v);
            } catch (ReflectiveOperationException e) {
                Log.w("HyperMax.Legend", "Cannot apply film page", e);
            }
        });
        if ("M10R".equals(CameraMonopan.selectedFilm())) {
            pager.post(() -> {
                try {
                    select.invoke(pager, 2);
                    sync.run();
                } catch (ReflectiveOperationException e) {
                    Log.w("HyperMax.Legend", "Cannot restore film page", e);
                }
            });
        }
        Log.d("HyperMax.Legend", "M10-R picker ready");
    }
}
