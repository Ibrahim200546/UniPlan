# OpenMLS desktop proof (not shipped)

Run with Rust **1.91.1** or compatible newer stable and a native C linker:

```sh
cargo +1.91.1 run --locked --manifest-path prototypes/chat-e2e/openmls-host/Cargo.toml
```

If not using rustup, run the 1.91.1 cargo binary with its sibling rustc on PATH and omit `+1.91.1`. This uses [published OpenMLS 0.9.2](https://docs.rs/crate/openmls/0.9.2) with pinned RustCrypto and BasicCredential 0.6.0. Cargo checks the registry checksums in the checked-in lockfile. In OpenMLS the GitHub release shown as “latest” need not be the latest published crate. Review [upstream security advisories](https://github.com/openmls/openmls/security/advisories) and re-run the suite before each Android dependency update; 0.9.0 / 0.9.1 miss later fixes.

The relay receives serialized public KeyPackages, Welcome messages, and ciphertext frames, and no secret, key state or clear application text. A test oracle passes expected public device identities directly to the two devices, representing independent verification; it accepts an authentic signature only when the identity and its signing key match. The host fixture tests:

- Validly signed package for the same name but a substituted key is rejected.
- Both devices decrypt direct messages exchanged in opposite directions; a duplicate frame fails.
- Three devices decrypt group data before removal. After a committed removal the remaining devices match on the new epoch; the removed device cannot decrypt even if it never receives the removal itself.
- Application frames are private MLS messages and do not contain the test plaintext.

This is a bounded demonstration of an official native engine, not a deployable client. It uses independent in-memory device state and a simulated relay, not Supabase, real accounts, persistent ratchet state, Android, backups, a verification UI, offline concurrency, or user file/schedule integration. File cryptography is tested separately in the adjacent Tink prototype. The full deployment gates are in [the design](../../../docs/CHAT_E2E_DESIGN.md).
