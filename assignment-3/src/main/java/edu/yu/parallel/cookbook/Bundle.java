package edu.yu.parallel.cookbook;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The page service's data file, {@code pages.bin}: gzip-compressed JSON, encrypted with AES-GCM.
 * Format: the 4 bytes {@code CKB1}, a 12-byte nonce, then the ciphertext with its tag.
 *
 * <p>Only {@link PageService} reads it. Submissions get every recipe from
 * {@link PageService#parsePage}; reading or decoding this file in any other way is not allowed.
 * The encryption makes that rule unmistakable; it is not meant to resist a determined reader.
 */
final class Bundle {
    static final String RESOURCE = "pages.bin";
    private static final byte[] MAGIC = {'C', 'K', 'B', '1'};
    private static final byte[] KEY = {
        (byte) 0x3d, (byte) 0x82, (byte) 0x1f, (byte) 0xc4, (byte) 0x6a, (byte) 0x97, (byte) 0x0e, (byte) 0x5b,
        (byte) 0xd1, (byte) 0x28, (byte) 0x73, (byte) 0xae, (byte) 0x44, (byte) 0xf9, (byte) 0x16, (byte) 0xc0};
    private static final int NONCE = 12, TAG_BITS = 128;

    private Bundle() {}

    /** The JSON text of an encoded bundle. */
    static byte[] decode(byte[] data) {
        if (data.length < MAGIC.length + NONCE || !Arrays.equals(data, 0, MAGIC.length, MAGIC, 0, MAGIC.length))
            throw new IllegalStateException("not a page service bundle");
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(KEY, "AES"),
                    new GCMParameterSpec(TAG_BITS, data, MAGIC.length, NONCE));
            byte[] gz = c.doFinal(data, MAGIC.length + NONCE, data.length - MAGIC.length - NONCE);
            try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(gz))) {
                return in.readAllBytes();
            }
        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalStateException("corrupt page service bundle", e);
        }
    }

    /** Encodes JSON text (for tests). */
    static byte[] encode(byte[] json) {
        try {
            ByteArrayOutputStream gz = new ByteArrayOutputStream();
            try (GZIPOutputStream out = new GZIPOutputStream(gz)) {
                out.write(json);
            }
            byte[] nonce = new byte[NONCE];
            new SecureRandom().nextBytes(nonce);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(KEY, "AES"), new GCMParameterSpec(TAG_BITS, nonce));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(MAGIC);
            out.write(nonce);
            out.write(c.doFinal(gz.toByteArray()));
            return out.toByteArray();
        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
