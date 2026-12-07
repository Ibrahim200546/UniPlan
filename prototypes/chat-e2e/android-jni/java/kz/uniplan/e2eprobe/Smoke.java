package kz.uniplan.e2eprobe;

import com.google.crypto.tink.InsecureSecretKeyAccess;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.StreamingAead;
import com.google.crypto.tink.TinkProtoKeysetFormat;
import com.google.crypto.tink.streamingaead.PredefinedStreamingAeadParameters;
import com.google.crypto.tink.streamingaead.StreamingAeadConfig2026;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class Smoke {
    private Smoke() {}

    // Never hand this test bridge real user data. It instantiates two separate Rust engine stores
    // but both stay in the same process with a synthetic relay.
    public static void main(String[] args) throws Exception {
        run();
        System.out.println("Native JNI + Tink exchange passed.");
    }

    public static void run() throws Exception {
        byte[] clear = "Жетісу: synthetic attachment (not sent to the relay)".getBytes(StandardCharsets.UTF_8);
        byte[] binding = "uniplan.fixture.file.1".getBytes(StandardCharsets.US_ASCII);
        byte[] reply = "UniPlan recipient fixture response".getBytes(StandardCharsets.UTF_8);
        com.google.crypto.tink.Configuration config = StreamingAeadConfig2026.get();
        KeysetHandle original = KeysetHandle.generateNew(
                PredefinedStreamingAeadParameters.AES128_GCM_HKDF_4KB, config);
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        try (OutputStream cipher = original.getPrimitive(config, StreamingAead.class)
                .newEncryptingStream(raw, binding)) {
            cipher.write(clear);
        }
        byte[] fileForRelay = raw.toByteArray();
        check(!contains(fileForRelay, clear), "File must be ciphertext");
        byte[] envelope = TinkProtoKeysetFormat.serializeKeyset(original, InsecureSecretKeyAccess.get(), config);
        try {
            byte[][] wireAndPlain = NativeMls.exchange(envelope, reply);
            try {
                check(wireAndPlain.length == 4, "JNI result");
                check(!contains(wireAndPlain[0], envelope), "Relay must not see the file keyset");
                check(!contains(wireAndPlain[2], reply), "Relay must not see reply");
                check(Arrays.equals(wireAndPlain[1], envelope), "Recipient received exact MLS keyset");
                check(Arrays.equals(wireAndPlain[3], reply), "Sender received exact MLS response");

                KeysetHandle received = TinkProtoKeysetFormat.parseKeyset(wireAndPlain[1],
                        InsecureSecretKeyAccess.get(), config);
                ByteArrayOutputStream recovered = new ByteArrayOutputStream();
                try (InputStream authenticated = received.getPrimitive(config, StreamingAead.class)
                        .newDecryptingStream(new ByteArrayInputStream(fileForRelay), binding)) {
                    byte[] buffer = new byte[256];
                    for (int n; (n = authenticated.read(buffer)) != -1; ) {
                        recovered.write(buffer, 0, n);
                    }
                    Arrays.fill(buffer, (byte) 0);
                }
                check(Arrays.equals(recovered.toByteArray(), clear), "Recipient decrypted test file");
            } finally {
                Arrays.fill(wireAndPlain[1], (byte) 0);
            }
        } finally {
            Arrays.fill(envelope, (byte) 0);
        }
        try {
            NativeMls.exchange(new byte[65_537], reply);
            throw new IllegalStateException("Bounded JNI rejects oversized payload");
        } catch (IllegalArgumentException expected) {
            // Checked before copying into native memory.
        }
    }

    private static boolean contains(byte[] source, byte[] marker) {
        outer: for (int i = 0; i <= source.length - marker.length; i++) {
            for (int j = 0; j < marker.length; j++) if (source[i + j] != marker[j]) continue outer;
            return true;
        }
        return false;
    }

    private static void check(boolean success, String assertion) {
        if (!success) throw new IllegalStateException(assertion);
    }
}
