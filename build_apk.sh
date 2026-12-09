#!/bin/bash
# Builds CarLauncher.apk without Gradle (needs: aapt, android.jar, dalvik-exchange, zipalign, apksigner, JDK)
set -e
cd "$(dirname "$0")"
JAR=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
T=$(mktemp -d)
mkdir $T/classes $T/gen
sed 's/<manifest /<manifest package="com.muhammed.carlauncher" android:versionCode="62" android:versionName="6.2" /' app/src/main/AndroidManifest.xml > $T/AndroidManifest.xml
aapt package -f -M $T/AndroidManifest.xml -S app/src/main/res $([ -d app/src/main/assets ] && echo -A app/src/main/assets) -I $JAR --min-sdk-version 21 --target-sdk-version 22 -J $T/gen -F $T/u.apk
javac -nowarn -encoding utf-8 -source 8 -target 8 -bootclasspath $JAR -d $T/classes $(find app/src/main/java $T/gen -name '*.java')
dalvik-exchange --dex --output=$T/classes.dex $T/classes
(cd $T && aapt add u.apk classes.dex >/dev/null)
zipalign -f 4 $T/u.apk $T/a.apk
[ -f signing.keystore ] || keytool -genkeypair -keystore signing.keystore -storepass carlauncher -keypass carlauncher -alias car -keyalg RSA -keysize 2048 -validity 10000 -dname CN=CarLauncher
apksigner sign --ks signing.keystore --ks-pass pass:carlauncher --min-sdk-version 21 --out MZCars.apk $T/a.apk
rm -rf $T
