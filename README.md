# 简译

中文 / English / 日本語互译的安卓小工具。无广告、无账号、无推送，APK 约 41KB。

<p>
  <img src="docs/screenshots/translated.png" width="260" alt="翻译界面" />
  <img src="docs/screenshots/main.png" width="260" alt="主界面" />
  <img src="docs/screenshots/dark.png" width="260" alt="深色模式" />
</p>

## 功能

- 源语言自动识别（按文字系统：假名→日文，汉字→中文，拉丁字母→英文）
- 输入停顿约 0.9 秒自动翻译，也可点按钮
- 一键互换方向、粘贴、复制译文、朗读（系统 TTS）、分享译文
- 界面参考谷歌翻译/Papago：顶部语言栏 + 圆形互换按钮，输入/译文双卡片
- 历史记录只存本机，最多 50 条
- 在其他 App 里选中文字，菜单中点「简译」直接翻译；也支持分享文字进来
- 跟随系统深色模式
- 只有一个权限：联网

## 翻译接口

走微软 Edge 浏览器自带翻译的公开端点
`https://edge.microsoft.com/translate/translatetext`，免账号、免密钥，
质量为微软翻译在线版水平，国内可直连。

注意：这是**非官方端点**，微软没有承诺长期可用（旧的 token 端点已于
2026 年 8 月被关闭）。失效时软件会明确报错。翻译的文字会发送到微软服务器，
敏感内容请勿使用。

## 构建

不用 Gradle / AndroidX，纯 Java + SDK build-tools：

```bash
# 需要 JDK 17、Android SDK（platforms;android-34、build-tools;34.0.0）
# 本地把 JDK 放 tools/jdk、SDK 放 tools/sdk，或设置 JAVA_HOME / ANDROID_HOME
bash build.sh   # 产物 jianyi.apk
```

签名用的是本地生成的 debug keystore（`tools/debug.keystore`，不进仓库）。
自己用没问题；换密钥重新签名后需卸载旧版再装。

## 测试

```bash
# 语言识别单元测试（不需要模拟器）
javac -encoding UTF-8 -cp "build/classes:$ANDROID_HOME/platforms/android-34/android.jar" \
  -d /tmp test/TestDetect.java
java -cp "/tmp:build/classes:$ANDROID_HOME/platforms/android-34/android.jar" TestDetect
```

GitHub Actions 工作流（`.github/workflows/build.yml`）会在 push 时构建 APK、
跑识别测试，并在模拟器上安装启动做冒烟测试，APK 和截图作为 artifact 上传。

## 许可

[MIT](LICENSE)。本项目与微软无关，翻译结果由微软翻译服务提供。
