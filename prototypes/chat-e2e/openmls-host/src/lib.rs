// Desktop, synthetic fixture only. No Android, Supabase or real-user credentials.
// Device-key pinning here stands in for an independently authenticated QR exchange.
use openmls::prelude::*;
use openmls::prelude::tls_codec::Deserialize;
use openmls_basic_credential::SignatureKeyPair;
use openmls_rust_crypto::OpenMlsRustCrypto;

const CIPHERSUITE: Ciphersuite = Ciphersuite::MLS_128_DHKEMX25519_AES128GCM_SHA256_Ed25519;

struct Device {
    provider: OpenMlsRustCrypto,
    signer: SignatureKeyPair,
    credential: CredentialWithKey,
}

impl Device {
    fn new(id: &[u8]) -> Self {
        let provider = OpenMlsRustCrypto::default();
        let signer = SignatureKeyPair::new(CIPHERSUITE.signature_algorithm()).unwrap();
        signer.store(provider.storage()).unwrap();
        let credential = CredentialWithKey {
            credential: BasicCredential::new(id.to_vec()).into(),
            signature_key: signer.to_public_vec().into(),
        };
        Self { provider, signer, credential }
    }

    fn generate_public_key_package(&self) -> Vec<u8> {
        let bundle = KeyPackage::builder()
            .build(CIPHERSUITE, &self.provider, &self.signer, self.credential.clone())
            .unwrap();
        MlsMessageOut::from(bundle.key_package().clone()).to_bytes().unwrap()
    }

    fn create_group(&self) -> MlsGroup {
        let config = MlsGroupCreateConfig::builder()
            .ciphersuite(CIPHERSUITE)
            .wire_format_policy(PURE_CIPHERTEXT_WIRE_FORMAT_POLICY)
            .use_ratchet_tree_extension(true)
            .build();
        MlsGroup::new(&self.provider, &self.signer, &config, self.credential.clone()).unwrap()
    }

    fn join(&self, wire: &[u8], expected: &[(Vec<u8>, Vec<u8>)]) -> MlsGroup {
        let incoming = MlsMessageIn::tls_deserialize_exact(wire).unwrap();
        let MlsMessageBodyIn::Welcome(welcome) = incoming.extract() else { panic!("not a Welcome") };
        let join_config = MlsGroupJoinConfig::builder()
            .wire_format_policy(PURE_CIPHERTEXT_WIRE_FORMAT_POLICY)
            .use_ratchet_tree_extension(true)
            .build();
        let staged = StagedWelcome::new_from_welcome(&self.provider, &join_config, welcome, None).unwrap();
        // Pin the complete received roster before making the staged group active.
        let members: Vec<_> = staged.members().map(|m| (m.credential.serialized_content().to_vec(), m.signature_key)).collect();
        assert_eq!(members.len(), expected.len());
        assert!(members.iter().all(|m| expected.contains(m)));
        staged.into_group(&self.provider).unwrap()
    }

    fn expected(&self) -> (Vec<u8>, Vec<u8>) {
        (self.credential.credential.serialized_content().to_vec(), self.signer.to_public_vec())
    }
}

fn pin_checked_package(device: &Device, wire: &[u8], expected: &(Vec<u8>, Vec<u8>)) -> Option<KeyPackage> {
    let incoming = MlsMessageIn::tls_deserialize_exact(wire).ok()?;
    let MlsMessageBodyIn::KeyPackage(package) = incoming.extract() else { return None; };
    let package = package.validate(device.provider.crypto(), ProtocolVersion::Mls10).ok()?;
    let leaf = package.leaf_node();
    if leaf.credential().serialized_content() != expected.0 || leaf.signature_key().as_slice() != expected.1 {
        return None;
    }
    Some(package)
}

// In this in-memory transport, the relay is given only serialized public setup data
// or ciphertext, never a Device, group state, file key, or application plaintext.
#[derive(Default)]
struct Relay(Vec<Vec<u8>>);
impl Relay {
    fn deliver(&mut self, message: Vec<u8>, expected: WireFormat) -> usize {
        let read = MlsMessageIn::tls_deserialize_exact(&message).unwrap();
        assert_eq!(read.wire_format(), expected);
        let index = self.0.len();
        self.0.push(message);
        index
    }
    fn wire(&self, index: usize) -> &[u8] {
        &self.0[index]
    }
}

fn receive(group: &mut MlsGroup, device: &Device, wire: &[u8]) -> Option<ProcessedMessage> {
    let msg = MlsMessageIn::tls_deserialize_exact(wire).ok()?;
    if msg.wire_format() != WireFormat::PrivateMessage { return None; }
    group.process_message(&device.provider, msg.try_into_protocol_message().ok()?).ok()
}

fn check_application(group: &mut MlsGroup, device: &Device, wire: &[u8], sender: &Device, expected: &[u8]) {
    let outcome = receive(group, device, wire).expect("recipient must decrypt");
    assert_eq!(outcome.credential(), &sender.credential.credential);
    let ProcessedMessageContent::ApplicationMessage(body) = outcome.into_content() else {
        panic!("not application data")
    };
    assert_eq!(body.into_bytes(), expected);
}

fn group_with(alice: &Device, peers: &[&Device], relay: &mut Relay) -> (MlsGroup, usize) {
    let mut local = alice.create_group();
    let packages: Vec<_> = peers.iter().map(|peer| {
        let wire = relay.deliver(peer.generate_public_key_package(), WireFormat::KeyPackage);
        pin_checked_package(alice, relay.wire(wire), &peer.expected()).unwrap()
    }).collect();
    let (commit, welcome, _) = local.add_members(&alice.provider, &alice.signer, &packages).unwrap();
    relay.deliver(commit.to_bytes().unwrap(), WireFormat::PrivateMessage);
    let welcome = relay.deliver(welcome.to_bytes().unwrap(), WireFormat::Welcome);
    local.merge_pending_commit(&alice.provider).unwrap();
    (local, welcome)
}

fn send(relay: &mut Relay, group: &mut MlsGroup, device: &Device, text: &[u8]) -> usize {
    let frame = group.create_message(&device.provider, &device.signer, text).unwrap();
    let index = relay.deliver(frame.to_bytes().unwrap(), WireFormat::PrivateMessage);
    assert!(!relay.wire(index).windows(text.len()).any(|s| s == text));
    index
}

pub fn host_proof() {
    let alice = Device::new(b"alice-fixture-device");
    let bob = Device::new(b"bob-fixture-device");
    let carol = Device::new(b"carol-fixture-device");
    let replaced_bob = Device::new(b"bob-fixture-device");
    let mut relay = Relay::default();
    let spoofed = relay.deliver(replaced_bob.generate_public_key_package(), WireFormat::KeyPackage);
    assert!(pin_checked_package(&alice, relay.wire(spoofed), &bob.expected()).is_none(),
            "a self-consistent package with wrong pinned key must be refused");

    let (mut dm_alice, welcome) = group_with(&alice, &[&bob], &mut relay);
    let mut dm_bob = bob.join(relay.wire(welcome), &[alice.expected(), bob.expected()]);
    assert_eq!(dm_alice.epoch_authenticator().as_slice(), dm_bob.epoch_authenticator().as_slice());
    let direct = "UniPlan private A→B fixture".as_bytes();
    let wire = send(&mut relay, &mut dm_alice, &alice, direct);
    check_application(&mut dm_bob, &bob, relay.wire(wire), &alice, direct);
    assert!(receive(&mut dm_bob, &bob, relay.wire(wire)).is_none(), "MLS replay must fail");
    let response = "UniPlan private B→A fixture".as_bytes();
    let wire = send(&mut relay, &mut dm_bob, &bob, response);
    check_application(&mut dm_alice, &alice, relay.wire(wire), &bob, response);

    let (mut group_alice, welcome) = group_with(&alice, &[&bob, &carol], &mut relay);
    let expected = [alice.expected(), bob.expected(), carol.expected()];
    let mut group_bob = bob.join(relay.wire(welcome), &expected);
    let mut group_carol = carol.join(relay.wire(welcome), &expected);
    let pre = "UniPlan group before removal fixture".as_bytes();
    let wire = send(&mut relay, &mut group_alice, &alice, pre);
    check_application(&mut group_bob, &bob, relay.wire(wire), &alice, pre);
    check_application(&mut group_carol, &carol, relay.wire(wire), &alice, pre);

    let old_epoch = group_alice.epoch();
    let bob_leaf = group_alice.members().find(|member| member.signature_key == bob.signer.to_public_vec()).unwrap().index;
    let (removal, welcome, _) = group_alice.remove_members(&alice.provider, &alice.signer, &[bob_leaf]).unwrap();
    assert!(welcome.is_none());
    let wire = relay.deliver(removal.to_bytes().unwrap(), WireFormat::PrivateMessage);
    group_alice.merge_pending_commit(&alice.provider).unwrap();
    let commit = receive(&mut group_carol, &carol, relay.wire(wire)).unwrap();
    assert_eq!(commit.credential(), &alice.credential.credential);
    let ProcessedMessageContent::StagedCommitMessage(commit) = commit.into_content() else { panic!("not commit") };
    group_carol.merge_staged_commit(&carol.provider, *commit).unwrap();
    assert_ne!(group_alice.epoch(), old_epoch);
    assert_eq!(group_carol.epoch_authenticator().as_slice(), group_alice.epoch_authenticator().as_slice());
    let post = "UniPlan group after removal fixture".as_bytes();
    let current_wire = send(&mut relay, &mut group_alice, &alice, post);
    check_application(&mut group_carol, &carol, relay.wire(current_wire), &alice, post);
    assert!(receive(&mut group_bob, &bob, relay.wire(current_wire)).is_none(),
            "withholding removal must not let old epoch decrypt");
    let commit = receive(&mut group_bob, &bob, relay.wire(wire)).unwrap();
    assert_eq!(commit.credential(), &alice.credential.credential);
    let ProcessedMessageContent::StagedCommitMessage(commit) = commit.into_content() else { panic!("not commit") };
    group_bob.merge_staged_commit(&bob.provider, *commit).unwrap();
    assert!(!group_bob.is_active());
    assert!(receive(&mut group_bob, &bob, relay.wire(current_wire)).is_none());

    println!("Patched OpenMLS host proof passed: pinned-key substitution rejected; two-way DM and replay rejection; three-device group removal rotates epoch; removed device cannot decrypt even with removal withheld; relay application frames are ciphertext.");
}

// Bounded independently pinned two-device exchange exercised through JNI.
// Returns ciphertext relay frames and bytes actually recovered by each peer.
pub fn synthetic_jni_round_trip(left: &[u8], right: &[u8]) -> [Vec<u8>; 4] {
    assert!(!left.is_empty() && left.len() <= 65536);
    assert!(!right.is_empty() && right.len() <= 65536);
    let alice = Device::new(b"jni-alice-fixture-device");
    let bob = Device::new(b"jni-bob-fixture-device");
    let fake = Device::new(b"jni-bob-fixture-device");
    let mut relay = Relay::default();
    let substitute = relay.deliver(fake.generate_public_key_package(), WireFormat::KeyPackage);
    assert!(pin_checked_package(&alice, relay.wire(substitute), &bob.expected()).is_none());
    let (mut alice_group, welcome) = group_with(&alice, &[&bob], &mut relay);
    let mut bob_group = bob.join(relay.wire(welcome), &[alice.expected(), bob.expected()]);
    let left_wire = send(&mut relay, &mut alice_group, &alice, left);
    let at_bob = take_application(&mut bob_group, &bob, relay.wire(left_wire), &alice);
    assert!(receive(&mut bob_group, &bob, relay.wire(left_wire)).is_none());
    let right_wire = send(&mut relay, &mut bob_group, &bob, right);
    let at_alice = take_application(&mut alice_group, &alice, relay.wire(right_wire), &bob);
    [relay.wire(left_wire).to_vec(), at_bob, relay.wire(right_wire).to_vec(), at_alice]
}

fn take_application(group: &mut MlsGroup, device: &Device, frame: &[u8], sender: &Device) -> Vec<u8> {
    let recognized = receive(group, device, frame).expect("verified message");
    assert_eq!(recognized.credential(), &sender.credential.credential);
    let ProcessedMessageContent::ApplicationMessage(data) = recognized.into_content() else {
        panic!("expected application frame");
    };
    data.into_bytes()
}
