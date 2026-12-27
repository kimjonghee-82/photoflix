#!/bin/bash
# 필요: apt install aapt apksigner zipalign dalvik-exchange libandroid-23-java, JDK
set -e
cd "$(dirname "$0")"; J=/usr/lib/android-sdk/platforms/android-23/android.jar
rm -rf out; mkdir -p out/classes
mkdir -p assets; node make-assets.js
[ -f seed.json ] && cp seed.json assets/ || echo '[]' > assets/seed.json  # 처음 설치 때 넣어 둘 영상(비공개)
javac -nowarn --release 8 -cp $J -d out/classes src/kr/photoflix/app/*.java
dalvik-exchange --dex --output=out/classes.dex out/classes
aapt package -f -M AndroidManifest.xml -S res -A assets -I $J -F out/a.apk
(cd out && aapt add a.apk classes.dex >/dev/null)
zipalign -f 4 out/a.apk out/b.apk
[ -f release.jks ] || keytool -genkeypair -keystore release.jks -storepass photoflix -alias app -keyalg RSA -keysize 2048 -validity 10000 -dname CN=Photoflix
apksigner sign --ks release.jks --ks-pass pass:photoflix --out ../photoflix.apk out/b.apk
apksigner verify -v --min-sdk-version 23 ../photoflix.apk
