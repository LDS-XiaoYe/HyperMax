// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.hooker;

import com.hypermax.core.R;
import com.hypermax.dashboard.DashboardFragment;

public final class SystemFrameworkFragment extends DashboardFragment {
    @Override public int getPreferenceScreenResId() {
        return R.xml.system_framework;
    }
}
