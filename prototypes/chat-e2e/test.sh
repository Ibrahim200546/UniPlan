#!/usr/bin/env bash
# Standalone: downloads only pinned JVM dependencies, uses no Android or server credentials.
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")"
build="$(mktemp -d)"
trap 'rm -rf -- "$build"' EXIT
base=https://repo.maven.apache.org/maven2
fetch() {
  local coordinate="$1" filename="$2" expected="$3"
  curl --fail --silent --show-error --location --retry 2 --max-time 45 \
    "$base/$coordinate" --output "$build/$filename"
  echo "$expected  $build/$filename" | sha256sum --check --status
}
fetch com/google/crypto/tink/tink/1.24.0/tink-1.24.0.jar tink.jar 463bb0cddc8131379c4f87d8185a0314f651286c28e52a8dea5df206d8a3e175
fetch com/google/protobuf/protobuf-java/4.33.6/protobuf-java-4.33.6.jar protobuf.jar c24b2464ecfe9ac1d44e3a8fe281fca09e6ad2ca73dbd689dd7d6d719df987b5
fetch com/google/code/gson/gson/2.13.2/gson-2.13.2.jar gson.jar dd0ce1b55a3ed2080cb70f9c655850cda86c206862310009dcb5e5c95265a5e0
fetch com/google/errorprone/error_prone_annotations/2.41.0/error_prone_annotations-2.41.0.jar annotations.jar a56e782b5b50811ac204073a355a21d915a2107fce13ec711331ad036f660fcc
fetch com/google/code/findbugs/jsr305/3.0.2/jsr305-3.0.2.jar jsr305.jar 766ad2a0783f2687962c8ad74ceecc38a28b9f72a2d085ee438b7813e928d0c7
mkdir "$build/classes"
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" --release 17 -cp "$build/*" -d "$build/classes" AttachmentCipher.java AttachmentCipherTest.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$build/classes:$build/*" AttachmentCipherTest
