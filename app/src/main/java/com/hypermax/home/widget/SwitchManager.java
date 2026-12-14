package com.hypermax.home.widget;

import android.content.res.Resources;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;

import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.RecyclerView;

import com.hypermax.R;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.IntConsumer;

public class SwitchManager {

    private final ViewGroup mParent;
    private final GlassNavigationView mNavigation;
    private final Map<View, Integer> mBaseBottomPaddings = new WeakHashMap<>();
    private final Map<ViewGroup, Boolean> mOriginalClipToPadding = new WeakHashMap<>();

    private HomeViewPage2 lastPager;
    private long lastLayoutRevision;
    private int lastInset;
    private IntConsumer mUserListener;

    public SwitchManager(ViewGroup parent, int menuRes) {
        mParent = parent;
        Resources res = parent.getResources();
        mNavigation = new GlassNavigationView(parent.getContext());
        PopupMenu popup = new PopupMenu(parent.getContext(), parent);
        popup.inflate(menuRes);
        mNavigation.submitMenu(popup.getMenu(), 0);
        mNavigation.setOnSelected(index -> setSelectedPosition(index, true));

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
            res.getDimensionPixelSize(R.dimen.switch_view_width),
            res.getDimensionPixelSize(R.dimen.os4_switch_view_height),
            Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        int margin = res.getDimensionPixelSize(R.dimen.os4_switch_view_margin_bottom);
        int heightId = res.getIdentifier("navigation_bar_height", "dimen", "android");
        int minInset = heightId == 0 ? 0 : res.getDimensionPixelSize(heightId);
        params.bottomMargin = margin + minInset;
        ViewCompat.setOnApplyWindowInsetsListener(mNavigation, (view, insets) -> {
            int bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom;
            int target = margin + Math.max(bottom, minInset);
            if (params.bottomMargin != target) {
                params.bottomMargin = target;
                view.setLayoutParams(params);
            }
            return insets;
        });
        parent.addView(mNavigation, params);
        parent.getViewTreeObserver().addOnGlobalLayoutListener(this::updatePageClearance);
        ViewCompat.requestApplyInsets(mNavigation);
    }

    public void setSelectedPosition(int position, boolean notify) {
        mNavigation.setSelectedIndex(position);
        if (notify && mUserListener != null) {
            mUserListener.accept(position);
        }
    }

    public void setOnSwitchChangeListener(IntConsumer listener) {
        mUserListener = listener;
    }

    public void show() {
        mNavigation.setVisibility(View.VISIBLE);
        updatePageClearance();
    }

    public void hide() {
        mNavigation.setVisibility(View.GONE);
        updatePageClearance();
    }

    private void updatePageClearance() {
        View pager = mParent.findViewById(R.id.vp_fragments);
        if (pager == null) return;
        if (pager.getLayoutParams() instanceof FrameLayout.LayoutParams params
            && params.bottomMargin != 0) {
            params.bottomMargin = 0;
            pager.setLayoutParams(params);
        }
        FrameLayout.LayoutParams bar = (FrameLayout.LayoutParams) mNavigation.getLayoutParams();
        int inset = mNavigation.getVisibility() == View.VISIBLE ? bar.height + bar.bottomMargin : 0;
        if (pager instanceof HomeViewPage2 homePager) {
            long revision = homePager.getLayoutRevision();
            if (homePager == lastPager && revision == lastLayoutRevision && inset == lastInset) return;
            lastPager = homePager;
            lastLayoutRevision = revision;
            lastInset = inset;
        }
        applyBottomInset(pager, inset);
    }

    /**
     * Lets page content scroll behind the floating bar while keeping the last
     * entries reachable above it.
     */
    private void applyBottomInset(View view, int extra) {
        if (view instanceof RecyclerView || view instanceof NestedScrollView
            || view instanceof ScrollView) {
            Integer base = mBaseBottomPaddings.get(view);
            if (base == null) {
                base = view.getPaddingBottom();
                mBaseBottomPaddings.put(view, base);
            }
            ViewGroup scroller = (ViewGroup) view;
            if (extra > 0 && scroller.getClipToPadding()) {
                mOriginalClipToPadding.put(scroller, true);
                scroller.setClipToPadding(false);
            } else if (extra == 0 && mOriginalClipToPadding.remove(scroller) != null) {
                scroller.setClipToPadding(true);
            }
            int target = base + extra;
            if (view.getPaddingBottom() != target) {
                view.setPadding(view.getPaddingLeft(), view.getPaddingTop(),
                    view.getPaddingRight(), target);
            }
            return;
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                applyBottomInset(group.getChildAt(i), extra);
            }
        }
    }
}
