# Android 版をビルドする

Linux または WSL2 で、Git、Python 3.11 以降（venv を含む）、Bazelisk、JDK 21、Gradle 9.5.0 と Android SDK が必要です。リポジトリ直下で実行します。WSL2 ではネイティブの作業ディレクトリを Linux 側に置くとビルドが速くなります。

```sh
# ANDROID_HOME を使用する Android SDK の場所に設定しておく
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" \
  'platforms;android-37.0' 'build-tools;37.0.0' 'cmake;3.22.1' 'ndk;28.2.13676358'
bash scripts/prepare-engine.sh
gradle :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
python3 scripts/verify-apk.py app/build/outputs/apk/debug/app-debug.apk
```

準備スクリプトは、原版 Mozkey と llama.cpp の固定コミットを取得し、Android 用パッチを適用します。Mozc の JNI は原版で指定された NDK r29 を使ってビルドし、Zenz の推論ライブラリは上記の NDK を使ってビルドします。辞書の依存関係を Bazel で検査し、追加の日次辞書が含まれている場合は停止します。モデルとトークナイザーのパッチは SHA-256 を照合します。

中間ファイルの置き場所は `MOZKEY_BUILD_DIR`、並列数は `NATIVE_JOBS` で指定できます。最終的に `build/upstreamAssets`、`build/upstreamJava`、`build/upstreamJni` を Gradle がアプリに取り込みます。

## 端末でテストする

新しいエミュレーターにデバッグ APK とテスト APK を入れ、実際の変換・候補のタップ・設定の保存・ライセンス表示などを確認できます。配布 APK とローカルのデバッグ APK は署名が異なるので、開発用の端末またはエミュレーターを使ってください。

```sh
gradle :app:installDebug :app:installDebugAndroidTest
adb shell am instrument -w org.mozkey.inputmethod.fold6.test/jp.mozkey.fold6.DeviceChecks
```

## 配布 APK

`gradle :app:assembleRelease :app:lintRelease` で `app/build/outputs/apk/release/app-release-unsigned.apk` ができます。署名済み APK に対して内容とアラインメントを確認します。公開用の秘密鍵はリポジトリに含めていません。

```sh
python3 scripts/verify-apk.py "$APK"
"$ANDROID_HOME/build-tools/37.0.0/apksigner" verify --print-certs "$APK"
"$ANDROID_HOME/build-tools/37.0.0/zipalign" -c -P 16 4 "$APK"
sha256sum "$APK"
```

旧版からの移行試験では、まずベータ3の「ユーザー辞書」に読み `foldtest`、単語 `FoldUpgradeEntry` を登録し、フリック感度を 12 dp にします。配布鍵で署名した新版を `adb install -r` で上書きし、同じ鍵で署名したテスト APK を入れてから、計装テストに `-e upgrade true` を付けて実行します。
