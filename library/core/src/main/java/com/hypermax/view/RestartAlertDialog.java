/*
 * This file is part of HyperMax.

 * HyperMax is free software: you can redistribute it and/or modify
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
package com.hypermax.view;

import android.content.Context;

import com.hypermax.core.R;

import java.util.Arrays;
import java.util.function.Consumer;

import fan.appcompat.app.AlertDialog;

public class RestartAlertDialog extends AlertDialog {
    public RestartAlertDialog(Context context, String[] names, Consumer<int[]> restart) {
        super(context);
        setTitle(R.string.hypermax_restart_quick);
        MultipleChoiceView view = new MultipleChoiceView(context);
        view.setData(Arrays.asList(names), null);
        view.deselectAll();
        view.setOnCheckedListener(checked -> {
            dismiss();
            int[] indices = new int[checked.size()];
            int count = 0;
            for (int i = 0; i < checked.size(); i++) {
                if (checked.valueAt(i)) indices[count++] = checked.keyAt(i);
            }
            restart.accept(Arrays.copyOf(indices, count));
        });
        setView(view);
    }
}
