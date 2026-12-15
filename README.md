<p align="center">
  <img src="imgs/hypermax-icon.png" width="132" alt="HyperMax">
</p>

<h1 align="center">HyperMax</h1>

HyperMax 是一款 LSPosed 模块，给 HyperOS 4 添加一些功能，专门重点适配 Rust + Flutter App。愿景是让澎湃OS变的更加可用。

目前只适配 **HyperOS 4（Android 17，arm64）**

## 下载安装

1. 打开 [GitHub Actions](https://github.com/LDS-XiaoYe/HyperMax/actions/workflows/ci_build.yml)，选择 `main` 分支最近一次成功的构建。
2. 在页面底部的 **Artifacts** 下载 `HyperMax-版本号-日期-release`，解压后安装 APK。
3. 在 LSPosed 里启用 HyperMax，确认勾选了下面四个作用域，然后重启手机。

| 作用域 | 包名 |
| --- | --- |
| 系统桌面 | `com.miui.home` |
| 系统界面 | `com.android.systemui` |
| 负一屏 | `com.miui.personalassistant` |
| 系统框架 | `system` |

使用 HyperOS Runtime 桌面时，建议使用构建号 7846 或更高、支持 libxposed API 102 的 LSPosed。

## 常用设置

打开 HyperMax，进入「系统桌面」。如果同时装了 [HyperMax Ceiler](https://github.com/LDS-XiaoYe/HyperCeiler)，建议同一项功能只在一个模块里开启。

| 想改什么 | 去哪里找 |
| --- | --- |
| 调整桌面行列数和屏幕两侧留白 | 布局 |
| 改图标大小、应用名称字号 | 图标与标题 |
| 让文件夹占满屏幕宽度、调整每行图标数量 | 布局 → 文件夹 |
| 在底栏多放几个应用 | 底栏 → 解锁底栏图标数量限制 |
| 在底栏图标下方显示应用名称 | 底栏 → 显示应用标题 |
| 调整屏幕两侧的返回手势热区 | 手势与导航 |
| 分别设置滑过卡片、关闭卡片时的振动 | 最近任务 → 卡片振动 |

## 设置没生效？

- **所有设置都没生效**：先检查 LSPosed 里是否启用了 HyperMax，以及「系统桌面」是否还在作用域里。确认后重启系统桌面。
- **选项是灰色的**：部分功能还没适配当前桌面，暂时无法开启。
- **更新系统桌面后，只有个别设置失效**：即使系统版本没变，单独更新桌面也可能影响适配。请在 [Issues](https://github.com/LDS-XiaoYe/HyperMax/issues) 里附上系统版本、系统桌面版本、HyperMax 版本和具体操作步骤。布局问题最好带一张截图。

## 致谢与许可

HyperMax 的部分代码来自 [HyperCeiler](https://github.com/ReChronoRain/HyperCeiler)。感谢原作者和所有贡献者。

本项目采用 [GNU AGPL v3.0](LICENSE) 许可，保留原有版权声明。
