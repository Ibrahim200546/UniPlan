import com.google.crypto.tink.KeysetHandle;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.GeneralSecurityException;
import java.util.*;
import java.util.stream.Stream;

public final class AttachmentCipherTest {
    interface Attempt { void run() throws Exception; }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("uniplan-file-aead-");
        try {
            Path original = dir.resolve("original");
            byte[] clear = new byte[11_717];
            new Random(7).nextBytes(clear);
            byte[] text = "Жетісу UniPlan — тестовое вложение".getBytes(StandardCharsets.UTF_8);
            System.arraycopy(text, 0, clear, 0, text.length);
            Files.write(original, clear);
            UUID room = UUID.randomUUID(), transfer = UUID.randomUUID();
            var ctx = new AttachmentCipher.Context(room, transfer, clear.length);
            KeysetHandle key = AttachmentCipher.newFileKey();
            Path ciphertext = AttachmentCipher.encrypt(original, dir, ctx, key);
            byte[] sealed = Files.readAllBytes(ciphertext);
            require(Files.size(ciphertext) > clear.length, "ciphertext carries overhead");
            require(!contains(sealed, text), "UTF-8 preview is not visible to Storage");
            require(!Arrays.equals(sealed, Files.readAllBytes(AttachmentCipher.encrypt(original, dir, ctx,
                    AttachmentCipher.newFileKey()))), "fresh key and ciphertext per file");
            require(Arrays.equals(clear, Files.readAllBytes(
                    AttachmentCipher.decryptToVerifiedPrivateFile(ciphertext, dir, ctx, key))), "round-trip");

            expectDenied(dir, () -> AttachmentCipher.decryptToVerifiedPrivateFile(ciphertext, dir, ctx,
                    AttachmentCipher.newFileKey()));
            expectDenied(dir, () -> AttachmentCipher.decryptToVerifiedPrivateFile(ciphertext, dir,
                    new AttachmentCipher.Context(UUID.randomUUID(), transfer, clear.length), key));
            expectDenied(dir, () -> AttachmentCipher.decryptToVerifiedPrivateFile(ciphertext, dir,
                    new AttachmentCipher.Context(room, UUID.randomUUID(), clear.length), key));
            expectDenied(dir, () -> AttachmentCipher.decryptToVerifiedPrivateFile(ciphertext, dir,
                    new AttachmentCipher.Context(room, transfer, clear.length - 1), key));
            Path modified = Files.write(dir.resolve("modified"), Arrays.copyOf(sealed, sealed.length - 27));
            expectDenied(dir, () -> AttachmentCipher.decryptToVerifiedPrivateFile(modified, dir, ctx, key));
            sealed[sealed.length - 32] ^= 1;
            Files.write(modified, sealed);
            expectDenied(dir, () -> AttachmentCipher.decryptToVerifiedPrivateFile(modified, dir, ctx, key));
            Files.write(modified, clear);
            expectDenied(dir, () -> AttachmentCipher.decryptToVerifiedPrivateFile(modified, dir, ctx, key));
            expectDenied(dir, () -> AttachmentCipher.encrypt(original, dir,
                    new AttachmentCipher.Context(room, transfer, clear.length - 1), AttachmentCipher.newFileKey()));
            try {
                new AttachmentCipher.Context(room, transfer, AttachmentCipher.LIMIT + 1);
                throw new AssertionError("oversize accepted");
            } catch (IllegalArgumentException expected) {}
            System.out.println("Attachment cipher checks passed: round-trip, confidentiality, randomized output, wrong key, wrong room/transfer/size, truncation, tampering, plaintext injection, oversize and no partial file exposure.");
        } finally {
            try (Stream<Path> paths = Files.walk(dir)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    private static boolean contains(byte[] bytes, byte[] text) {
        for (int i = 0; i <= bytes.length - text.length; ++i)
            if (Arrays.equals(bytes, i, i + text.length, text, 0, text.length)) return true;
        return false;
    }

    private static void expectDenied(Path dir, Attempt run) throws Exception {
        long before = files(dir);
        try { run.run(); throw new AssertionError("invalid input accepted"); }
        catch (IOException | GeneralSecurityException expected) {}
        require(files(dir) == before,"partial/unverified file retained");
    }

    private static long files(Path dir) throws IOException {
        try (Stream<Path> files = Files.list(dir)) { return files.count(); }
    }

    private static void require(boolean value, String check) {
        if (!value) throw new AssertionError(check);
    }
}
