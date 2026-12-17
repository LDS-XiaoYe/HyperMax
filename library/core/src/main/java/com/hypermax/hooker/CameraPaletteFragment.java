// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.hooker;

import com.hypermax.core.R;
import com.hypermax.dashboard.DashboardFragment;

public class CameraPaletteFragment extends DashboardFragment {
    @Override public int getPreferenceScreenResId() {
        return R.xml.palette_camera;
    }
}
