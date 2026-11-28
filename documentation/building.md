# 构建与签名

需要 JDK 21、Android SDK 37、Build Tools 37.0.0、NDK 28.2.13676358、CMake 3.22.1；设置 ANDROID_HOME 指向自己的 SDK。Gradle Wrapper 已固定版本及分发包 SHA-256。构建辅助检查使用 Python 3.10 或更新版本的标准库。

```sh
sdkmanager "platforms;android-37.0" "build-tools;37.0.0" "ndk;28.2.13676358" "cmake;3.22.1"
./gradlew testFDroidDebugUnitTest :app:lintFDroidRelease :app:assembleFDroidRelease \
  -Pandroid.injected.build.abi=arm64-v8a -Pandroid.injected.testOnly=false --max-workers=2
```

首次构建会从 Maven/Google 仓库下载依赖，并下载固定版本 OpenCV 与 ncnn 源码 ZIP。下载及解压前检查 SHA-256，解压限制在指定源目录内。Debug 与 Release 都从源码构建原生库，不需要私人预编译二进制。源码下载位于忽略的 src/release 目录和 build 缓存中，不进入 Git；源码及依赖准备齐全后可以离线构建。

仅指定 ARM64 时，未签名产物为 app/build/intermediates/apk/fDroid/release/app-fDroid-arm64-v8a-release-unsigned.apk。省略 ABI 参数可构建项目声明的其他架构，耗时相应增加。Debug 包名为 com.xm.zidonghua.debug，Release 为 com.xm.zidonghua。当前最低 Android 7.0 / API 24。

## 本地签名

源码不提供正式签名证书或私钥。以下变量由构建者在本机设置，勿将密码、真实路径、密钥或令牌写入提交。

```sh
ZDH_BUILD_TOOLS="$ANDROID_HOME/build-tools/37.0.0"
"$ZDH_BUILD_TOOLS/zipalign" -f -P 16 4 "$UNSIGNED_APK" "$ALIGNED_APK"
"$ZDH_BUILD_TOOLS/apksigner" sign --ks "$ZDH_KEYSTORE" \
  --ks-key-alias "$ZDH_KEY_ALIAS" --ks-pass "file:$ZDH_PASSWORD_FILE" \
  --out "$SIGNED_APK" "$ALIGNED_APK"
"$ZDH_BUILD_TOOLS/apksigner" verify --verbose "$SIGNED_APK"
"$ZDH_BUILD_TOOLS/zipalign" -c -P 16 4 "$SIGNED_APK"
python3 scripts/check-release-privacy.py "$SIGNED_APK"
```

自己的后续覆盖安装应沿用自己的签名。公开签名证书指纹有助于核对来源，私钥和密码不公开。发布 APK 时同时提供准确对应的源码及许可证；本仓库不依靠缺失代码或限制用户自行签名来防止第三方冒充。

## 发布检查

```sh
python3 scripts/check-source-tree.py
python3 scripts/check-source-privacy.py --include-history
python3 scripts/check-publication.py
python3 -B -m unittest discover -s scripts -p 'test_*.py'
./gradlew -p build-logic :source-download:test --max-workers=2
```

应用内许可证由公开声明和许可文件生成，勿手动编辑 build 目录内的生成副本。修改内置模型、运行依赖或许可时，应同步核对第三方清单；变更隐私处理说明时，应更新协议日期及确认版本。
