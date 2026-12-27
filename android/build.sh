#!/bin/bash
# 필요: apt install aapt apksigner zipalign dalvik-exchange libandroid-23-java, JDK
set -e
cd "$(dirname "$0")"; J=/usr/lib/android-sdk/platforms/android-23/android.jar
mkdir -p ../release; rm -rf out; mkdir -p out/classes
mkdir -p assets; node make-assets.js
echo '[]' > assets/seed.json  # 공개하는 APK 이므로 개인 영상은 넣지 않는다
javac -nowarn --release 8 -cp $J -d out/classes src/kr/photoflix/app/*.java
dalvik-exchange --dex --output=out/classes.dex out/classes
aapt package -f -M AndroidManifest.xml -S res -A assets -I $J -F out/a.apk
(cd out && aapt add a.apk classes.dex >/dev/null)
zipalign -f 4 out/a.apk out/b.apk
[ -f release.jks ] || keytool -genkeypair -keystore release.jks -storepass photoflix -alias app -keyalg RSA -keysize 2048 -validity 10000 -dname CN=Photoflix
apksigner sign --ks release.jks --ks-pass pass:photoflix --v4-signing-enabled false --out ../release/photoflix.apk out/b.apk
apksigner verify -v --min-sdk-version 23 ../release/photoflix.apk
aapt dump badging ../release/photoflix.apk | sed -nE "s/.*versionCode='([0-9]+)' versionName='([^']+)'.*/{\"code\":\1,\"name\":\"\2\"}/p" > ../release/version.json
cat ../release/version.json
