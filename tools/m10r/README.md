# HyperMax M10-R 离线模型包

小米 15 本地测试版，面向 arm64 和高通 HTP V79。模型只用于传奇一瞬的当代经典 JPEG 成片。取景继续使用相机预览 LUT。

## 本地构建

准备 JDK 25、Android SDK 37.0、Build Tools 37.0.0、NDK 28.2.13676358、QAIRT 2.47 的 QNN 头文件和官方 qnn-runtime 2.47.0 AAR。设置 JAVA_HOME 和 ANDROID_HOME。在 Windows 的 tools/m10r 目录执行以下命令。

```powershell
python build.py <相机APK路径> <含QnnInterface.h的目录> <qnn-runtime-2.47.0.aar路径>
Set-Location ../../app
../gradlew.bat :app:assembleDebug
```

脚本仅从输入 APK 读取两份匹配 SHA-256 的模型数据。模型和运行库不进入 Git。请自行准备有权使用的文件。主包的 app/src/main/assets 还需要本地的 legend_m10r.webp、legend_m10r_icon.webp 和 leica_filter_param_m10r_preview.bin 才能在旧版相机出现第三页。前两项取自小米 18 相机的 xhdpi 资源 legendary_leica_m10r_template 和 legendary_leica_m10r_icon。

先用本地 Android 调试密钥构建模型包，脚本会将公钥证书摘要写入主包的 Debug 资源。主包据此核对模型包签名。安装两个 APK 后重启相机进程。模型包不需要 LSPosed 作用域，也不申请网络和存储权限。

## 验证

打开传奇一瞬，选择当代经典。使用 adb logcat -s HyperMax.Legend HM.M10R 查看结果。M10-R model=high 或 low 表示模型返回了 JPEG，M10R replaced original 表示相机端校验通过并替换了原片。仅看到预览 LUT 或缩略图更新无法确认模型已执行。

相机每 250 毫秒读取曝光指数和色温，按快门时固定分支。曝光指数大于 260 且色温低于 4692 K 时使用 low，元数据缺失时使用 high。仅处理 512 至 8192 像素边长、最多 2400 万像素的图像。输出为 sRGB SDR JPEG，不保留 HDR 增益图。

模型调用失败时保留原片。卸载模型包后相机恢复原有编辑器路径。

## 下载入口

主包在相机设置页提供模型包下载入口。点击后从 GitHub Release 标签 `m10r-v1.1` 下载 `HyperMax-M10R.apk` 到应用私有缓存，核对文件大小和 SHA-256 后调用系统安装器。已安装时可以单独卸载。发布新版时同步更新 M10rDownload 中的版本号、地址、长度和摘要。未包含 M10-R 预览资源的主包隐藏入口。

1.1 版按需解压本次拍摄使用的模型，用完即释放，不将解压副本写入手机存储。升级安装必须沿用原签名。当前脚本使用本机调试密钥，仅供本地测试。正式版使用 HyperMax 发布密钥对 aligned.apk 签名，主包通过 M10rPackage 校验证书。调试签名与正式签名不同，切换时先卸载旧模型包。
