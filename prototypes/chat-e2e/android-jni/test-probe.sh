#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")"
root="$PWD"
: "${JAVA_HOME:?Set JAVA_HOME to a JDK 17 installation}"
mode="${1:-host}"
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT
mkdir -p "$work/classes" "$work/jars"
export CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-$work/target}"
maven=https://repo.maven.apache.org/maven2
google=https://dl.google.com/dl/android/maven2
fetch() {
    local base="$1" path="$2" name="$3" checksum="$4"
    curl --fail --location --silent --show-error --retry 2 --max-time 45 "$base/$path" -o "$work/jars/$name"
    echo "$checksum  $work/jars/$name" | sha256sum --check --status
}
fetch "$maven" com/google/code/gson/gson/2.13.2/gson-2.13.2.jar gson.jar dd0ce1b55a3ed2080cb70f9c655850cda86c206862310009dcb5e5c95265a5e0
fetch "$maven" com/google/errorprone/error_prone_annotations/2.41.0/error_prone_annotations-2.41.0.jar errorprone.jar a56e782b5b50811ac204073a355a21d915a2107fce13ec711331ad036f660fcc
fetch "$maven" com/google/code/findbugs/jsr305/3.0.2/jsr305-3.0.2.jar jsr305.jar 766ad2a0783f2687962c8ad74ceecc38a28b9f72a2d085ee438b7813e928d0c7
case "$mode" in
  host)
    fetch "$maven" com/google/crypto/tink/tink/1.24.0/tink-1.24.0.jar tink.jar 463bb0cddc8131379c4f87d8185a0314f651286c28e52a8dea5df206d8a3e175
    fetch "$maven" com/google/protobuf/protobuf-java/4.33.6/protobuf-java-4.33.6.jar protobuf.jar c24b2464ecfe9ac1d44e3a8fe281fca09e6ad2ca73dbd689dd7d6d719df987b5
    cargo build --locked --manifest-path native/Cargo.toml
    "$JAVA_HOME/bin/javac" --release 8 -cp "$work/jars/*" -d "$work/classes" java/kz/uniplan/e2eprobe/*.java
    "$JAVA_HOME/bin/java" -Xcheck:jni -Djava.library.path="$CARGO_TARGET_DIR/debug" \
        -cp "$work/classes:$work/jars/*" kz.uniplan.e2eprobe.Smoke
    ;;
  android)
    : "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to NDK r27d}"
    : "${ANDROID_HOME:?Set ANDROID_HOME to an SDK with platform and build-tools 35}"
    output="${2:?Supply an absolute output APK path}"
    [[ "$output" = /* && ! -e "$output" ]] || { echo 'Expected a new absolute path' >&2; exit 1; }
    bt="$ANDROID_HOME/build-tools/35.0.0"
    platform="$ANDROID_HOME/platforms/android-35/android.jar"
    command -v readelf >/dev/null
    export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android24-clang"
    export CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS="-Clink-arg=-Wl,-z,max-page-size=16384"
    test -x "$CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER"
    cargo build --locked --target aarch64-linux-android --manifest-path native/Cargo.toml
    native="$CARGO_TARGET_DIR/aarch64-linux-android/debug/libuniplan_e2e_probe.so"
    readelf -h "$native" | grep 'Machine:.*AArch64'
    readelf --dyn-syms -W "$native" | grep 'Java_kz_uniplan_e2eprobe_NativeMls_exchange$'
    readelf -d "$native" | grep 'Shared library: \[libc.so\]'
    readelf -lW "$native" | awk '/^ *LOAD / {n++; if ($NF != "0x4000") bad=1} END {exit !(n && !bad)}'
    fetch "$maven" com/google/crypto/tink/tink-android/1.24.0/tink-android-1.24.0.jar tink-android.jar 86ff5d879d4ac5e827ae3974c90fce1a25e7c2698538af833ed824efbfe4c06e
    fetch "$google" androidx/annotation/annotation-jvm/1.8.2/annotation-jvm-1.8.2.jar androidx.jar 9aab326d9492800991854360ac248f493ce7f7c3183519309b78ace9e240f6f6
    "$JAVA_HOME/bin/javac" --release 8 -cp "$platform:$work/jars/*" -d "$work/classes" \
        java/kz/uniplan/e2eprobe/*.java android/SmokeActivity.java
    "$JAVA_HOME/bin/jar" cf "$work/probe.jar" -C "$work/classes" .
    mkdir -p "$work/apk/lib/arm64-v8a"
    "$bt/d8" --release --min-api 24 --lib "$platform" --output "$work/apk" "$work/probe.jar" "$work/jars/"*.jar
    "$bt/aapt2" link -I "$platform" --manifest "$root/android/AndroidManifest.xml" -o "$work/unsigned.apk"
    cp "$native" "$work/apk/lib/arm64-v8a/"
    (cd "$work/apk"; zip -q -0 "$work/unsigned.apk" classes*.dex lib/arm64-v8a/libuniplan_e2e_probe.so)
    "$bt/zipalign" -P 16 4 "$work/unsigned.apk" "$work/aligned.apk"
    "$JAVA_HOME/bin/keytool" -genkeypair -keyalg EC -dname 'CN=UniPlan offline probe' \
        -alias probe -keystore "$work/probe.jks" -storepass offline-probe -keypass offline-probe -validity 365 >/dev/null 2>&1
    "$bt/apksigner" sign --ks "$work/probe.jks" --ks-pass pass:offline-probe \
        --key-pass pass:offline-probe --out "$work/signed.apk" "$work/aligned.apk"
    "$bt/apksigner" verify --verbose "$work/signed.apk"
    cp -- "$work/signed.apk" "$output"
    echo "Arm64 package built and verified; Android runtime check still requires a device: $output"
    ;;
  *) echo 'Usage: test-probe.sh [host | android /absolute/new-probe.apk]' >&2; exit 2 ;;
esac
