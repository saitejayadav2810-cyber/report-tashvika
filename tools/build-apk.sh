#!/bin/bash
# Manual build for Report Tashvika — report-tashvika variant of manual-build/build.sh
# (same pipeline: aapt2 compile/link, kotlinc + Compose plugin, hand-written
# Room impl stubs, d8, zipalign, apksigner). The original build.sh is NOT
# edited; this copy only changes the app paths/package and the output APK.
set -e -u
export JAVA_HOME=~/workspace/android-sdk/jdk17
export PATH=$JAVA_HOME/bin:$PATH

MB=~/workspace/manual-build
SDK=~/workspace/android-sdk
APP=~/workspace/report-tashvika/app/src/main
STUBS=~/workspace/report-tashvika/stubs
OUT=~/workspace/report-tashvika/app/build/outputs/apk/debug/app-debug.apk
BT=$SDK/build-tools/34.0.0
ANDROID_JAR=$SDK/platforms/android-34/android.jar
BUILD=$MB/build-report-tashvika
KOTLINC=$MB/tools/kotlinc

echo "=== [1/9] prepare dirs"
rm -rf "$BUILD"
mkdir -p "$BUILD"/{res_compiled,aar,res_apk,gen,kotlin_classes,ksp_java,ksp_classes,r_classes,dex}
mkdir -p "$(dirname "$OUT")"

echo "=== [2/9] aapt2 compile: app resources"
$BT/aapt2 compile --dir "$APP/res" -o "$BUILD/res_compiled/app.zip"

echo "=== [3/9] aapt2 compile: library resources (+ nested libs jars)"
> "$BUILD/aar_res_list.txt"
mkdir -p "$BUILD/aar_libs"
for aar in "$MB"/deps/*.aar; do
    name=$(basename "$aar" .aar)
    tmp="$BUILD/aar/$name"
    rm -rf "$tmp"; mkdir -p "$tmp"
    unzip -q -o "$aar" -d "$tmp"
    if [ -d "$tmp/res" ]; then
        # skip empty res dirs
        if [ -n "$(ls -A "$tmp/res")" ]; then
            $BT/aapt2 compile --dir "$tmp/res" -o "$BUILD/res_compiled/$name.zip" 2>/dev/null \
                && echo "$BUILD/res_compiled/$name.zip" >> "$BUILD/aar_res_list.txt" \
                || echo "  (aapt2 compile skipped for $name)"
        fi
    fi
    # AARs can bundle extra classes in libs/*.jar (e.g. emoji2's repackaged
    # flatbuffer classes). AGP dexes those; the manual build must too, or the
    # classes are missing at runtime (NoClassDefFoundError).
    if [ -d "$tmp/libs" ]; then
        for lj in "$tmp"/libs/*.jar; do
            [ -f "$lj" ] && cp "$lj" "$BUILD/aar_libs/${name}_$(basename "$lj")"
        done
    fi
done
echo "compiled $(wc -l < "$BUILD/aar_res_list.txt") library resource zips"
echo "extracted $(ls "$BUILD/aar_libs" | wc -l) nested AAR libs jars"

echo "=== [4/9] aapt2 link"
# Manual build only: aapt2 needs package= in the manifest (Gradle uses
# namespace= from build.gradle.kts instead). Inject into a temp copy.
sed 's|<manifest xmlns:android=|<manifest package="com.saiteja.reporttashvika" xmlns:android=|' \
    "$APP/AndroidManifest.xml" > "$BUILD/AndroidManifest.xml"
# Inject the backend endpoint at build time (never committed).
if [ -n "${REPORT_TASHVIKA_ENDPOINT:-}" ]; then
    sed -i "s|REPLACE_WITH_DEPLOYMENT_URL|$REPORT_TASHVIKA_ENDPOINT|" "$BUILD/AndroidManifest.xml"
fi
VC=${VERSION_CODE:-1}
VN=${VERSION_NAME:-1.0.0}
$BT/aapt2 link -o "$BUILD/app-base.apk" \
    --manifest "$BUILD/AndroidManifest.xml" \
    -I "$ANDROID_JAR" \
    --min-sdk-version 26 --target-sdk-version 34 \
    --version-code "$VC" --version-name "$VN" \
    --output-text-symbols "$BUILD/app-R.txt" \
    --java "$BUILD/gen" \
    "$BUILD/res_compiled/app.zip" \
    $(cat "$BUILD/aar_res_list.txt" | tr '\n' ' ')
echo "linked: $(ls -la "$BUILD/app-base.apk" | awk '{print $5}') bytes"

echo "=== [4b/9] generate library R classes (AGP parity)"
# The manual pipeline previously generated only the app's R. Library code
# does getstatic on its own R (e.g. ComponentActivity -> androidx.activity.R$id,
# ColorStateListInflaterCompat -> androidx.core.R$styleable) which crashed at
# runtime with NoClassDefFoundError. Generate every library R from the AARs'
# R.txt files with the FINAL merged IDs, exactly like AGP does.
python3 "$MB/gen_lib_r.py" "$BUILD/app-R.txt" "$MB/deps" "$BUILD/gen_lib_r"
mkdir -p "$BUILD/r_lib_classes"
find "$BUILD/gen_lib_r" -name "R.java" > "$BUILD/r_lib_java.list"
wc -l "$BUILD/r_lib_java.list"
javac -nowarn -d "$BUILD/r_lib_classes" @"$BUILD/r_lib_java.list"
echo "library R classes compiled"

echo "=== [5/9] compile R.java"
find "$BUILD/gen" -name "R.java" > "$BUILD/r_java.list"
wc -l "$BUILD/r_java.list"
javac -nowarn -cp "$ANDROID_JAR" -d "$BUILD/r_classes" @"$BUILD/r_java.list"

echo "=== [6/9] kotlinc (Compose; Room impl hand-written, see stubs/)"
CP_DEPS=$(ls "$MB"/deps/classes/*.jar | tr '\n' ':')
CP_ALL="$CP_DEPS$ANDROID_JAR:$BUILD/r_classes:$KOTLINC/lib/kotlin-stdlib.jar"
find "$APP/java" -name "*.kt" > "$BUILD/kt.list"
wc -l "$BUILD/kt.list"
# NOTE: kotlin-compose-compiler-plugin-2.0.21.jar is the direct compiler plugin
# for CLI use. KSP cannot run on the kotlinc CLI here (its plugin targets the
# relocated embeddable API while the Compose plugin targets the CLI API), so
# the Room _Impl classes are hand-written in $MB/stubs and compiled with javac.
JAVA_OPTS="-Xmx768m" $KOTLINC/bin/kotlinc \
    -jvm-target 17 \
    -Xplugin="$MB/tools/kccp.jar" \
    -cp "$CP_ALL" \
    -d "$BUILD/kotlin_classes" \
    @"$BUILD/kt.list" 2>&1 | grep -vE "^warning:" | tail -20
echo "kotlinc done"

echo "=== [7/9] no stubs (framework SQLite build)"
mkdir -p "$BUILD/stub_classes"

echo "=== [8/9] d8: dex"
# d8 rejects the .kotlin_module metadata file; jar the classes first.
rm -f "$BUILD/app-classes.jar"
(cd "$BUILD/kotlin_classes" && zip -q -r "$BUILD/app-classes.jar" com)
(cd "$BUILD/r_classes" && zip -q -r "$BUILD/app-classes.jar" com)
(cd "$BUILD/r_lib_classes" && zip -q -r "$BUILD/app-classes.jar" .)
# Jar selection for d8.
# resolve.py downloads BOTH the KMP common/metadata jar (empty, 0 classes)
# AND the real -jvm jar for several artifacts. v1 used a blanket
# `grep -v "-jvm"` exclusion here, which dropped the REAL runtime classes for
# kotlinx.coroutines, androidx.lifecycle (LifecycleOwner), androidx.collection,
# okio, and DataStore Preferences -> NoClassDefFoundError in
# ScrollCounterApp.<init> and an instant crash on launch (v1.0.1 fix).
# Now: include every jar EXCEPT ones that would duplicate classes already
# provided by an extracted Android AAR (datastore-core-jvm), are referenced
# by nothing at runtime (atomicfu-jvm, serialization-protobuf-jvm), or the
# Maven kotlin-stdlib (we use the kotlinc-bundled one to avoid dupes).
EXCLUDE_JARS="datastore-core-jvm-1.1.1.jar|atomicfu-jvm-0.17.0.jar|kotlinx-serialization-protobuf-jvm-1.6.3.jar|kotlin-stdlib-2.0.21.jar"
DEPS_JARS=$(ls "$MB"/deps/classes/*.jar | grep -vE "$EXCLUDE_JARS" | tr '\n' ' ')
AAR_LIB_JARS=$(ls "$BUILD"/aar_libs/*.jar 2>/dev/null | tr '\n' ' ')
echo "dex inputs: $(echo "$DEPS_JARS" | wc -w) jars + $(echo "$AAR_LIB_JARS" | wc -w) AAR-nested jars"
$BT/d8 --min-api 26 --lib "$ANDROID_JAR" \
    --output "$BUILD/dex" \
    "$BUILD/app-classes.jar" \
    $DEPS_JARS \
    $AAR_LIB_JARS \
    "$KOTLINC/lib/kotlin-stdlib.jar" 2>&1 | grep -E "^Error|Compilation failed" | head -5
ls "$BUILD/dex"

echo "=== [8b/9] transitive closure dex check (permanent)"
# Replaces the old hand-picked class list. ART verifies the Application class
# at process start, so EVERY class referenced anywhere in the startup path's
# bytecode (constant pools, recursively) must be in the dex or the framework.
# This computes the full transitive closure from every app class and fails
# with exact missing class names. (This is what killed v1-v4: first the
# -jvm jars, then the library R classes and AAR-nested jars.)
(cd "$BUILD/kotlin_classes" && find com -name "*.class" | sed 's|/|.|g; s|\.class$||'; \
 cd "$BUILD/stub_classes" && find com -name "*.class" 2>/dev/null | sed 's|/|.|g; s|\.class$||') \
 | grep -v '\$' | sort -u > "$BUILD/seeds_all.txt"
python3 "$MB/dex_closure_check.py" \
    "$BUILD/dex" \
    "$ANDROID_JAR" \
    "$BUILD/seeds_all.txt" \
    "$BUILD/kotlin_classes" "$BUILD/stub_classes" "$BUILD/r_classes" "$BUILD/r_lib_classes" \
    $(ls "$MB"/deps/classes/*.jar | grep -vE "$EXCLUDE_JARS" | tr '\n' ' ') \
    $(ls "$BUILD"/aar_libs/*.jar 2>/dev/null | tr '\n' ' ') \
    "$KOTLINC/lib/kotlin-stdlib.jar"
echo "closure gate passed"

echo "=== [9/9] package, align, sign"
cp "$BUILD/app-base.apk" "$BUILD/app-unsigned.apk"
(cd "$BUILD/dex" && zip -q -j "$BUILD/app-unsigned.apk" classes*.dex)
$BT/zipalign -f 4 "$BUILD/app-unsigned.apk" "$BUILD/app-aligned.apk"
if [ ! -f "$MB/debug.keystore" ]; then
    keytool -genkeypair -keystore "$MB/debug.keystore" -alias androiddebugkey \
        -storepass android -keypass android -keyalg RSA -keysize 2048 -validity 10950 \
        -dname "CN=Android Debug,O=Android,C=US" 2>/dev/null
fi
$BT/apksigner sign --ks "$MB/debug.keystore" --ks-pass pass:android --key-pass pass:android \
    --out "$OUT" "$BUILD/app-aligned.apk"
$BT/apksigner verify --print-certs "$OUT" | head -4
ls -la "$OUT"
echo "BUILD OK"
