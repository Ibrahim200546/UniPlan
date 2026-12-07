// JVM-only design prototype. Not in the Android application or release build.
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.StreamingAead;
import com.google.crypto.tink.streamingaead.PredefinedStreamingAeadParameters;
import com.google.crypto.tink.streamingaead.StreamingAeadConfig2026;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.Objects;
import java.util.UUID;

final class AttachmentCipher {
    static final long LIMIT = 20L * 1024 * 1024;
    private static final byte[] DOMAIN = "UniPlan-File-v1".getBytes(StandardCharsets.US_ASCII);

    record Context(UUID room, UUID transfer, long size) {
        Context {
            Objects.requireNonNull(room);
            Objects.requireNonNull(transfer);
            if (size <= 0 || size > LIMIT) throw new IllegalArgumentException("Invalid payload size");
        }
        byte[] associatedData() {
            return ByteBuffer.allocate(DOMAIN.length + 40)
                    .put(DOMAIN).putLong(room.getMostSignificantBits()).putLong(room.getLeastSignificantBits())
                    .putLong(transfer.getMostSignificantBits()).putLong(transfer.getLeastSignificantBits())
                    .putLong(size).array();
        }
    }

    private AttachmentCipher() {}

    static KeysetHandle newFileKey() throws GeneralSecurityException {
        return KeysetHandle.generateNew(PredefinedStreamingAeadParameters.AES128_GCM_HKDF_4KB,
                StreamingAeadConfig2026.get());
    }

    // Caller must know size and use a newly generated key for each file. Directory is app-private.
    static Path encrypt(Path clearPath, Path privateDir, Context ctx, KeysetHandle key)
            throws IOException, GeneralSecurityException {
        StreamingAead cipher = key.getPrimitive(StreamingAeadConfig2026.get(), StreamingAead.class);
        Path result = Files.createTempFile(privateDir, "encrypted-", ".bin");
        try {
            try (InputStream clear = Files.newInputStream(clearPath);
                 OutputStream raw = Files.newOutputStream(result);
                 OutputStream encrypted = cipher.newEncryptingStream(raw, ctx.associatedData())) {
                copyExactly(clear, encrypted, ctx.size());
            }
            return result;
        } catch (IOException | GeneralSecurityException | RuntimeException failure) {
            deleteFailed(result, failure);
            throw failure;
        }
    }

    // Never give a caller partially authenticated plaintext. Export uses the returned verified file only.
    static Path decryptToVerifiedPrivateFile(Path ciphertext, Path privateDir, Context ctx, KeysetHandle key)
            throws IOException, GeneralSecurityException {
        StreamingAead cipher = key.getPrimitive(StreamingAeadConfig2026.get(), StreamingAead.class);
        Path result = Files.createTempFile(privateDir, "verified-", ".bin");
        try {
            try (InputStream raw = Files.newInputStream(ciphertext);
                 InputStream decrypted = cipher.newDecryptingStream(raw,ctx.associatedData());
                 OutputStream clear = Files.newOutputStream(result)) {
                copyExactly(decrypted, clear, ctx.size());
            }
            return result;
        } catch (IOException | GeneralSecurityException | RuntimeException failure) {
            deleteFailed(result, failure);
            throw failure;
        }
    }

    private static void copyExactly(InputStream in, OutputStream out, long expected) throws IOException {
        long written = 0;
        byte[] buf = new byte[4096];
        try {
            for (int count; (count = in.read(buf)) != -1; ) {
                if (Thread.currentThread().isInterrupted()) throw new IOException("Interrupted");
                written += count;
                if (written > expected) throw new IOException("Payload larger than expected");
                out.write(buf, 0, count);
            }
            if (written != expected) throw new IOException("Incomplete payload");
        } finally {
            java.util.Arrays.fill(buf, (byte) 0);
        }
    }

    private static void deleteFailed(Path path, Exception failure) {
        try { Files.deleteIfExists(path); }
        catch (IOException cleanup) { failure.addSuppressed(cleanup); }
    }
}
