#!/bin/bash
# Builds Expense-List.apk. Needs (Ubuntu): aapt apksigner zipalign dalvik-exchange android-sdk-platform-23 and a JDK.
# Raise VERSION for every update you install over an older one.
set -euo pipefail
cd "$(dirname "$0")"
VERSION=${VERSION:-1}
JAR=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
KEY=android/signing.keystore
# The signing key is private and not in the repository. Without one, a new key is made here.
if [ ! -f "$KEY" ]; then
  echo "No signing key found. Making a new one: the APK will not install over one signed with another key,"
  echo "and its SHA-1 (printed at the end) must be registered in Google Cloud."
  openssl rand -hex 16 | tr -d '\n' > android/signing.password
  keytool -genkeypair -keystore "$KEY" -storetype PKCS12 -storepass "$(cat android/signing.password)" -alias app \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Expense List"
fi
PASS=$(cat android/signing.password)
rm -rf build; mkdir -p build/{classes,assets,dex}
cp app/index.html build/assets/
javac -nowarn -source 8 -target 8 -bootclasspath "$JAR" -d build/classes $(find android/src -name '*.java')
dalvik-exchange --dex --min-sdk-version=24 --output=build/dex/classes.dex build/classes
aapt package -f -M android/AndroidManifest.xml -S android/res -A build/assets -I "$JAR" \
  --min-sdk-version 24 --target-sdk-version 34 --version-code "$VERSION" --version-name "1.$((VERSION-1))" -F build/raw.apk
(cd build/dex && aapt add ../raw.apk classes.dex >/dev/null)
zipalign -f 4 build/raw.apk build/aligned.apk
apksigner sign --ks "$KEY" --ks-pass "pass:$PASS" --min-sdk-version 24 --out Expense-List.apk build/aligned.apk
rm -f Expense-List.apk.idsig
apksigner verify --verbose --print-certs --min-sdk-version 24 Expense-List.apk | grep -E 'Verif|v[123]|SHA-1'
