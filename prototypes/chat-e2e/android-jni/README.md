# Offline Android arm64 OpenMLS/Tink JNI probe

This is a standalone, deliberately non-shipping proof. It has its own package `kz.uniplan.e2eprobe`, no Internet permission, no production keys, and no access to UniPlan app data. It is not the UniPlan APK or a complete E2E implementation. Do not feed it user data.

The Java fixture encrypts a small synthetic attachment with a fresh Tink Streaming AEAD file key. It sends the keyset inside one MLS application message through JNI. The native side instantiates two separate OpenMLS device stores, checks an independently known public identity/key, refuses a substituted validly signed KeyPackage and a replay, and allows a reply. Its simulated relay receives only serialized MLS frames. The Java peer uses the key bytes actually decrypted by the independent Rust recipient to recover the file; neither keyset nor clear file fixture is sent to the simulated relay. The eager synthetic API returns fixture plaintext to test assertions; it is not a production messaging surface. There are no server calls.

## Run the same JNI boundary on a desktop JVM
Linux x86-64, Rust 1.91.1 or compatible newer stable, JDK 17, and a C linker:

```sh
JAVA_HOME=/path/to/jdk17 ./test-probe.sh host
```

The script pins Java JAR hashes, builds from the Rust Cargo.lock, and runs JNI with `-Xcheck:jni`. It uses Tink Java 1.24.0 on desktop and the Tink Android 1.24.0 artifact in the APK. OpenMLS 0.9.2 remains the pinned MLS engine. The separate host group-removal demonstration is unchanged and can still be run.

## Build the arm64-only Android package
Use Linux x86-64, Android SDK platform 35/build tools 35.0.0, NDK r27d, and the Rust `aarch64-linux-android` target (for rustup: `rustup target add --toolchain 1.91.1 aarch64-linux-android`). From this directory:

```sh
JAVA_HOME=/path/to/jdk17 ANDROID_HOME=/path/to/sdk ANDROID_NDK_HOME=/path/to/ndk-r27d \
  ./test-probe.sh android /absolute/path/UniPlan-offline-crypto-probe.apk
```

The APK is signed only with a new ephemeral fixture key. For a development device you control, confirm its ABI is `arm64-v8a` and manually run `adb install <apk>`, then `adb shell am start -W -n kz.uniplan.e2eprobe/.SmokeActivity`. The screen and `adb logcat -s UniPlanE2eProbe` show a real PASS/FAIL. Uninstall an earlier fixture with the same package before replacing it if its ephemeral signature differs. These commands are for the isolated fixture only; they neither install over nor edit UniPlan.

## Verified scope
Cross-built `aarch64-linux-android` using r27d/API 24; the shared object has Android identification, the expected JNI export, Bionic `libc.so`/`libdl.so`, ELF64/AArch64 and 16 KiB load alignment. Packaged the arm64-only probe and verified v2/v3 signatures and ZIP alignment. Ran the JNI and Tink round trip on Linux with JDK 17, including refusal of an oversized JNI argument; re-ran the existing native direct/group proof. No Android process or Galaxy was available when the prototype was checked. APK artifact validation and desktop execution do not establish Android runtime compatibility. The fixture is a single process simulating two independent cryptographic peers, not a two-phone exchange. Persistence, user verification UI, real relay, multi-device lifecycle, and app integration are still release gates in [the design](../../../docs/CHAT_E2E_DESIGN.md).
