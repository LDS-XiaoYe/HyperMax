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
package com.hypermax.common.utils.api;


import com.hypermax.common.BuildConfig;

/**
 * 项目配置工具类
 * 提供构建类型判断功能
 */
public class ProjectApi {
    public static final String mAppModulePkg = BuildConfig.APP_MODULE_ID;

    public static final String PREFS_AUTHORITY = mAppModulePkg + ".provider.sharedprefs";
    public static final String PREFS_URI = "content://" + PREFS_AUTHORITY;
    // The original settings provider predates the com.hypermax application ID.
    public static final String SETTINGS_PREFIX = "com.hypermax".equals(mAppModulePkg) ? "hypermax" : mAppModulePkg;
    public static final String SETTINGS_AUTHORITY = SETTINGS_PREFIX + ".provider.settings";

    public static String getBuildType() {
        switch (BuildConfig.BUILD_TYPE) {
            case "release" -> {
                return "release";
            }
            case "beta" -> {
                return "beta";
            }
            case "canary" -> {
                return "canary";
            }
            case "debug" -> {
                return "debug";
            }
            default -> {
                return "unknown";
            }
        }
    }

   public static boolean isRelease() {
       return "release".equals(getBuildType());
   }

   public static boolean isBeta() {
       return "beta".equals(getBuildType());
   }

   public static boolean isCanary() {
       return "canary".equals(getBuildType());
   }

   public static boolean isDebug() {
       return "debug".equals(getBuildType());
   }
}
