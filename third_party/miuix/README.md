# MIUIX 本地 Maven 仓库

HyperMax 仅从此目录解析 `fan.miuix`。版本目录见 `gradle/libs.versions.toml`，当前版本为 `1.0.13.0`。发布者为 ReChronoRain，项目地址以原始 POM 中的 SCM 字段为准。

这里保存了 16 个直接依赖和 8 个传递依赖的原始 AAR、POM 及 Gradle 模块元数据。AndroidX 等其他组仍按项目配置解析。源码和 Javadoc 附件未收录。

升级时请同步更新版本目录与全部传递依赖，并核对每个 AAR 的 SHA-256 与对应 `.module` 文件中记录的值。
