#!/bin/sh
# Build script for MyHealth360 using kotlinc, d8, aapt2
set -eu

PROJECT_DIR=$(cd "$(dirname "$0")" && pwd)
cd "$PROJECT_DIR"

MIN_SDK=26
TARGET_SDK=34
VERSION_CODE=1
VERSION_NAME="1.0.0"
PACKAGE="com.myhealth360"
KEYSTORE="$HOME/.android/debug.keystore"
KS_ALIAS="androiddebugkey"
KS_PASS="android"
export KS_PASS

fail() { echo "build-apk: $*" >&2; exit 1; }
need() { command -v "$1" >/dev/null 2>&1 || fail "$1 is not installed."; }

for tool in aapt2 kotlinc javac jar d8 apksigner keytool; do need "$tool"; done

[ -f "app/src/main/AndroidManifest.xml" ] || fail "AndroidManifest.xml not found"

# Find android.jar
if [ -z "${ANDROID_JAR:-}" ]; then
    ANDROID_JAR=$(ls -d "$HOME"/android-sdk/platforms/android-*/android.jar 2>/dev/null | sort -V | tail -n 1 || true)
fi
[ -n "${ANDROID_JAR:-}" ] && [ -f "$ANDROID_JAR" ] || fail "android.jar not found at $ANDROID_JAR"

echo "Using android.jar: $ANDROID_JAR"

# Clean and create build directories
rm -rf app/build
mkdir -p app/build/classes app/build/dex app/build/gen app/build/kotlin app/build/all_classes

# Compile resources with aapt2
if [ -d "app/src/main/res" ] && [ -n "$(ls -A app/src/main/res 2>/dev/null)" ]; then
    echo "Compiling resources..."
    aapt2 compile --dir app/src/main/res -o app/build/res.zip
    LINK_INPUTS="app/build/res.zip"
else
    LINK_INPUTS=""
fi

ASSET_ARGS=""
[ -d "app/src/main/assets" ] && ASSET_ARGS="-A app/src/main/assets"

echo "Linking resources..."
aapt2 link -I "$ANDROID_JAR" --manifest app/src/main/AndroidManifest.xml $ASSET_ARGS \
    --java app/build/gen --min-sdk-version "$MIN_SDK" --target-sdk-version "$TARGET_SDK" \
    --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
    -o app/build/base.apk $LINK_INPUTS

# Collect Kotlin source files
find app/src/main/java -name '*.kt' > app/build/kotlin_sources.txt
find app/build/gen -name '*.java' 2>/dev/null >> app/build/kotlin_sources.txt
find app/src/main/java -name '*.java' >> app/build/kotlin_sources.txt 2>/dev/null || true

[ -s app/build/kotlin_sources.txt ] || fail "no Kotlin/Java sources found"

# Prepare classpath
CLASSPATH_JARS="$ANDROID_JAR"

# Add library JARs from package cache if available
PACKAGE_CACHE="/data/user/0/com.androidharness.app/files/package-cache"
if [ -d "$PACKAGE_CACHE" ]; then
    for jar in $(find "$PACKAGE_CACHE" -name "*.jar" 2>/dev/null); do
        CLASSPATH_JARS="$CLASSPATH_JARS:$jar"
    done
fi

echo "Compiling Kotlin sources..."
# Compile with kotlinc
kotlinc \
    -cp "$CLASSPATH_JARS" \
    -d app/build/kotlin \
    @app/build/kotlin_sources.txt \
    -Xjvm-default=all \
    -opt-in=kotlin.RequiresOptIn \
    -opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi \
    -opt-in=androidx.lifecycle.ExperimentalLifecycleApi \
    -opt-in=androidx.datastore.ExperimentalDatastoreApi \
    -opt-in=androidx.health.connect.client.ExperimentalHealthConnectApi \
    -jvm-target 1.8

# Convert Kotlin classes to JAR
jar cf app/build/kotlin.jar -C app/build/kotlin .

# Compile generated Java sources
javac -source 8 -target 8 -bootclasspath "$CLASSPATH_JARS" -Xlint:-options \
    -d app/build/classes @app/build/kotlin_sources.txt 2>/dev/null || true

# Create classes JAR from Java sources
jar cf app/build/classes.jar -C app/build/classes . 2>/dev/null || true

# Combine all classes
cd app/build/all_classes
jar xf ../kotlin.jar
[ -f ../classes.jar ] && jar xf ../classes.jar
cd ../..

# Convert to DEX
echo "Converting to DEX..."
d8 --min-api "$MIN_SDK" --lib "$ANDROID_JAR" --output app/build/dex app/build/all_classes

# Package APK
echo "Packaging APK..."
cp app/build/base.apk app/build/unsigned.apk
for dex in app/build/dex/classes*.dex; do
    [ -f "$dex" ] && jar --update --file app/build/unsigned.apk -C app/build/dex "$(basename "$dex")"
done

# Sign APK
if [ ! -f "$KEYSTORE" ]; then
    mkdir -p "$(dirname "$KEYSTORE")"
    keytool -genkeypair -keystore "$KEYSTORE" -storepass "$KS_PASS" -keypass "$KS_PASS" \
        -alias "$KS_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=Android Debug,O=Android,C=US"
fi

OUT="app/build/myhealth360.apk"
apksigner sign --ks "$KEYSTORE" --ks-key-alias "$KS_ALIAS" \
    --ks-pass env:KS_PASS --key-pass env:KS_PASS --out "$OUT" app/build/unsigned.apk
apksigner verify "$OUT"

echo "APK: $OUT"
echo "Package: $PACKAGE"
