package com.danmuji.dactyl.store;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * API 키 금고({@link KeyVault}) 단위 테스트 — 가짜 AES-GCM 백엔드와 메모리 저장소로 검증.
 */
public class KeyVaultTest {

    /** 테스트용 AES-256-GCM 백엔드 (Android Keystore 대신 JCE 기본 키 사용) */
    private static final class FakeAesGcm implements KeyVault.Crypto {
        private final byte[] key;

        FakeAesGcm(byte[] key) {
            this.key = key;
        }

        @Override
        public byte[] encrypt(byte[] plaintext) throws Exception {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"));
            byte[] iv = cipher.getIV();
            byte[] ct = cipher.doFinal(plaintext);
            byte[] blob = new byte[1 + iv.length + ct.length];
            blob[0] = (byte) iv.length;
            System.arraycopy(iv, 0, blob, 1, iv.length);
            System.arraycopy(ct, 0, blob, 1 + iv.length, ct.length);
            return blob;
        }

        @Override
        public byte[] decrypt(byte[] blob) throws Exception {
            int ivLength = blob[0] & 0xff;
            byte[] iv = new byte[ivLength];
            System.arraycopy(blob, 1, iv, 0, ivLength);
            byte[] ct = new byte[blob.length - 1 - ivLength];
            System.arraycopy(blob, 1 + ivLength, ct, 0, ct.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
            return cipher.doFinal(ct);
        }
    }

    private static final class MemStorage implements KeyVault.Storage {
        final Map<String, String> map = new HashMap<>();

        @Override
        public String get(String name) {
            return map.get(name);
        }

        @Override
        public void put(String name, String value) {
            map.put(name, value);
        }

        @Override
        public void remove(String name) {
            map.remove(name);
        }
    }

    private static byte[] key(int seed) {
        byte[] k = new byte[32];
        for (int i = 0; i < k.length; i++) k[i] = (byte) (seed + i * 7);
        return k;
    }

    @Test
    public void mask_showsLastFourOnlyForLongKeys() {
        assertEquals("••••••••••••K7Q2", KeyVault.mask("AIzaSyAbCdEfGhIjKlMnOpK7Q2"));
        assertEquals("••••••••", KeyVault.mask("shortkey"));
        assertEquals("••••••••", KeyVault.mask("12345678901"));
        assertEquals("••••••••••••9012", KeyVault.mask("123456789012"));
        assertEquals("", KeyVault.mask(null));
        assertEquals("", KeyVault.mask("   "));
    }

    @Test
    public void saveThenLoad_roundTripsAndStoresOnlyCiphertext() {
        MemStorage storage = new MemStorage();
        KeyVault vault = new KeyVault(new FakeAesGcm(key(1)), storage);
        String secret = "AIzaSy-test-secret-key-1234567890";

        assertTrue(vault.save(KeyVault.KEY_GEMINI, secret));
        assertEquals(secret, vault.load(KeyVault.KEY_GEMINI));
        assertTrue(vault.has(KeyVault.KEY_GEMINI));

        String stored = storage.get(KeyVault.KEY_GEMINI);
        assertNotNull(stored);
        assertTrue(stored.startsWith("v1:"));
        assertFalse("평문이 저장소에 남으면 안 된다", stored.contains(secret));
        assertFalse(stored.contains("test-secret"));
        assertEquals("••••••••••••7890", vault.masked(KeyVault.KEY_GEMINI));
    }

    @Test
    public void save_returnsFalseForInvalidInputAndNeverStoresPlaintext() {
        MemStorage storage = new MemStorage();
        KeyVault vault = new KeyVault(new FakeAesGcm(key(2)), storage);
        assertFalse(vault.save(null, "x"));
        assertFalse(vault.save("", "x"));
        assertFalse(vault.save("name", null));
        assertTrue(storage.map.isEmpty());
    }

    @Test
    public void save_returnsFalseWhenCryptoFails() {
        KeyVault.Crypto broken = new KeyVault.Crypto() {
            @Override
            public byte[] encrypt(byte[] plaintext) throws Exception {
                throw new Exception("keystore unavailable");
            }

            @Override
            public byte[] decrypt(byte[] blob) throws Exception {
                throw new Exception("keystore unavailable");
            }
        };
        MemStorage storage = new MemStorage();
        KeyVault vault = new KeyVault(broken, storage);
        assertFalse(vault.save("k", "secret-value-123456"));
        assertTrue(storage.map.isEmpty());
    }

    @Test
    public void load_returnsNullForMissingOrMalformedStoredValue() {
        MemStorage storage = new MemStorage();
        KeyVault vault = new KeyVault(new FakeAesGcm(key(3)), storage);
        assertNull(vault.load("missing"));
        assertNull(vault.load(null));

        storage.put("plain", "not-encrypted");
        assertNull(vault.load("plain"));

        storage.put("bad64", "v1:@@@not-base64@@@");
        assertNull(vault.load("bad64"));

        storage.put("short", "v1:");
        assertNull(vault.load("short"));
    }

    @Test
    public void load_returnsNullWhenCiphertextIsTamperedOrKeyIsWrong() throws Exception {
        MemStorage storage = new MemStorage();
        KeyVault vault = new KeyVault(new FakeAesGcm(key(4)), storage);
        assertTrue(vault.save("k", "AIzaSy-very-secret-key-0000"));
        String stored = storage.get("k");
        byte[] blob = Base64.getDecoder().decode(stored.substring(3));
        blob[blob.length - 1] ^= 0x01; // 암호문 1비트 변조
        storage.put("k", "v1:" + Base64.getEncoder().encodeToString(blob));
        assertNull(vault.load("k"));

        // 다른 키로 복호화 시도
        MemStorage other = new MemStorage();
        KeyVault v1 = new KeyVault(new FakeAesGcm(key(5)), other);
        assertTrue(v1.save("k", "secret-key-abcdefghij"));
        KeyVault v2 = new KeyVault(new FakeAesGcm(key(6)), other);
        assertNull(v2.load("k"));
    }

    @Test
    public void remove_deletesStoredSecret() {
        MemStorage storage = new MemStorage();
        KeyVault vault = new KeyVault(new FakeAesGcm(key(7)), storage);
        assertTrue(vault.save("k", "secret-key-abcdefghij"));
        vault.remove("k");
        assertFalse(vault.has("k"));
        assertNull(vault.load("k"));
        vault.remove(null); // null이어도 예외 없음
    }

    @Test
    public void keyNameFor_mapsProviderToStorageName() {
        assertEquals(KeyVault.KEY_GEMINI, KeyVault.keyNameFor("gemini"));
        assertEquals(KeyVault.KEY_OPENAI, KeyVault.keyNameFor("openai"));
        assertEquals(KeyVault.KEY_OPENAI, KeyVault.keyNameFor("OpenAI"));
        assertEquals(KeyVault.KEY_GEMINI, KeyVault.keyNameFor(null));
    }

    @Test
    public void encryptionUsesFreshIvSoSamePlaintextDiffers() {
        MemStorage storage = new MemStorage();
        KeyVault vault = new KeyVault(new FakeAesGcm(key(8)), storage);
        vault.save("a", "same-secret-value-1234");
        vault.save("b", "same-secret-value-1234");
        assertFalse(storage.get("a").equals(storage.get("b")));
        assertEquals(new String("same-secret-value-1234".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8),
                vault.load("a"));
    }
}
