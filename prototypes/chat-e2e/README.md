# Non-shipping file encryption experiment
Run `JAVA_HOME=/path/to/jdk17 ./prototypes/chat-e2e/test.sh` at the repository root. Needs JDK 17, Bash, curl and sha256sum; it checks pinning before compiling. All temporary artifacts and data are synthetic. No credentials, network database, Android code, or Gradle dependencies are affected.

The proof exercises Google Tink Streaming AEAD with a file-local key and fixed-width room/transfer/size binding. Integrity is checked before returning a private plaintext output; errors remove temporary files. It intentionally passes a test key in process to both ends. It does **not** prove device-to-device key delivery or that the APK supports E2E; see `docs/CHAT_E2E_DESIGN.md`.
