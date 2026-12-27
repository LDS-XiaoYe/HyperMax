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
package com.hypermax.dashboard;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;
import androidx.preference.PreferenceGroup;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.hypermax.common.base.BasePreferenceFragment;
import com.hypermax.common.utils.PrefsBridge;
import com.hypermax.core.R;
import com.hypermax.utils.PersistConfig;

public abstract class SettingsPreferenceFragment extends BasePreferenceFragment {

    public String mTitle;
    public int mTitleResId = 0;

    public int mPreferenceResId = 0;

    private String mPreferenceKey;
    private boolean mPreferenceHighlighted = false;
    private final String SAVE_HIGHLIGHTED_KEY = "android:preference_highlighted";

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        highlightPreferenceIfNeeded(mPreferenceKey);

        RecyclerView listView = getListView();
        if (listView != null) {
            listView.setHasFixedSize(true);
            listView.setItemAnimator(null);

            RecyclerView.RecycledViewPool pool = listView.getRecycledViewPool();
            for (int i = 0; i < 15; i++) {
                pool.setMaxRecycledViews(i, 10);
            }

            RecyclerView.LayoutManager lm = listView.getLayoutManager();
            if (lm instanceof LinearLayoutManager) {
                ((LinearLayoutManager) lm).setInitialPrefetchItemCount(6);
            }
        }
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        setThemeRes(PersistConfig.isAprilFoolsThemeView ? R.style.Os4AprilFoolsSubSettingsTheme : R.style.Os4SubSettingsTheme);
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            mPreferenceHighlighted = savedInstanceState.getBoolean(SAVE_HIGHLIGHTED_KEY);
        }
    }

    @Override
    public void onCreatePreferencesBefore(Bundle bundle, String s) {
        Bundle args = getArguments();
        if (args != null) {
            mTitle = args.getString(":fragment:show_title");
            mTitleResId = args.getInt(":fragment:show_title_resid");
            mPreferenceKey = args.getString(":settings:fragment_args_key");
            mPreferenceResId = args.getInt(":settings:fragment_resId");
        }
        if (mTitleResId != 0) setTitle(mTitleResId);
        if (!TextUtils.isEmpty(mTitle)) setTitle(mTitle);
        super.onCreatePreferencesBefore(bundle, s);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(SAVE_HIGHLIGHTED_KEY, mPreferenceHighlighted);
    }

    public void highlightPreferenceIfNeeded(String key) {
        if (isAdded() && !mPreferenceHighlighted && !TextUtils.isEmpty(key)) {
            RecyclerView list = getListView();
            OneShotPreDrawListener.add(list, () -> requestHighlight(key));
            mPreferenceHighlighted = true;
            // Dynamic preferences can move the target while MIUIX is scrolling to its initial index.
            list.addOnScrollListener(new RecyclerView.OnScrollListener() {
                @Override
                public void onScrollStateChanged(@NonNull RecyclerView view, int state) {
                    if (state == RecyclerView.SCROLL_STATE_SETTLING) return;
                    view.removeOnScrollListener(this);
                    if (state != RecyclerView.SCROLL_STATE_IDLE
                            || !(view.getAdapter() instanceof PreferenceGroup.PreferencePositionCallback positions)
                            || !(view.getLayoutManager() instanceof LinearLayoutManager layout)) return;

                    int position = positions.getPreferenceAdapterPosition(key);
                    if (position == RecyclerView.NO_POSITION) return;
                    View row = layout.findViewByPosition(position);
                    android.graphics.Rect visible = new android.graphics.Rect();
                    if (row == null || !row.getGlobalVisibleRect(visible) || visible.height() < row.getHeight()) {
                        layout.scrollToPositionWithOffset(position, view.getHeight() / 4);
                    }
                }
            });
        }
    }

    public SubSettings getSubSettings() {
        return (SubSettings) getActivity();
    }

    public SharedPreferences getSharedPreferences() {
        return PrefsBridge.getSharedPreferences();
    }

    public boolean hasKey(String key) {
        if (getSharedPreferences() != null) {
            return getSharedPreferences().contains(key);
        }
        return false;
    }

    public boolean cleanKey(String key) {
        if (hasKey(key)) {
            PrefsBridge.removeByApp(key);
            return true;
        }
        return hasKey(key);
    }

}
