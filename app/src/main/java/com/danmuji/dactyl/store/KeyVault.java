package com.danmuji.dactyl.store;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * API 키 금고 — Android Keystore의 AES-GCM 키로 암호화해 앱 전용 SharedPreferences에 저장한다.
 *
 * <p>평문은 저장소·백업·로그 어디에도 남지 않는다({@code allowBackup="false"}).
 * 저장 형식: {@code "v1:" + Base64(iv(1바이트 길이 + IV) + ciphertext+tag)}.</p>
 *
 * <p>암호화·저장소를 인터페이스({@link Crypto}, {@link Storage})로 분리해 두어 JVM 단위 테스트에서는
 * 가짜 AES-GCM 구현으로 저장·복호화·변조 감지·마스킹을 그대로 검증한다.</p>
 */
public final class KeyVault {

    public static final String KEY_GEMINI = "api_key_gemini";
    public static final String KEY_OPENAI = "api_key_openai";

    private static final String PREFS_NAME = "dactyl_vault";
    private static final String KEYSTORE_PROVIDER = "AndroidKeyStore";
    private static final String KEY_ALIAS = "dactyl_key_vault_v1";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;
    private static final String BLOB_PREFIX = "v1:";

    /** 암호화 백엔드 — 운영: Android Keystore, 테스트: 가짜 AES-GCM */
    public interface Crypto {
        byte[] encrypt(byte[] plaintext) throws Exception;

        byte[] decrypt(byte[] blob) throws Exception;
    }

    /** 저장소 백엔드 — 운영: SharedPreferences, 테스트: 메모리 Map */
    public interface Storage {
        String get(String name);

        void put(String name, String value);

        void remove(String name);
    }

    private final Crypto crypto;
    private final Storage storage;

    public KeyVault(Crypto crypto, Storage storage) {
        this.crypto = crypto;
        this.storage = storage;
    }

    /** provider("gemini"/"openai")에 대응하는 저장 이름 */
    public static String keyNameFor(String provider) {
        return "openai".equalsIgnoreCase(provider) ? KEY_OPENAI : KEY_GEMINI;
    }

    /** 값을 암호화해 저장한다. 실패하면 false(평문 저장 안 함). */
    public synchronized boolean save(String name, String value) {
        if (name == null || name.isEmpty() || value == null) return false;
        try {
            byte[] blob = crypto.encrypt(value.getBytes(StandardCharsets.UTF_8));
            if (blob == null || blob.length == 0) return false;
            storage.put(name, BLOB_PREFIX + Base64.getEncoder().encodeToString(blob));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 복호화해 돌려준다. 없거나 복호화(무결성) 실패면 null. */
    public synchronized String load(String name) {
        if (name == null) return null;
        String stored = storage.get(name);
        if (stored == null || !stored.startsWith(BLOB_PREFIX)) return null;
        try {
            byte[] blob = Base64.getDecoder().decode(stored.substring(BLOB_PREFIX.length()));
            byte[] plain = crypto.decrypt(blob);
            if (plain == null) return null;
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    public synchronized boolean has(String name) {
        return load(name) != null;
    }

    public synchronized void remove(String name) {
        if (name != null) storage.remove(name);
    }

    /** 화면에 보여 줄 마스킹 문자열(예: ••••••••••••K7Q2). 없으면 "". */
    public synchronized String masked(String name) {
        return mask(load(name));
    }

    /** 키 마스킹 — 12자 이상이면 앞을 가리고 끝 4자리만 보여 준다. 짧은 키는 전부 가린다. */
    public static String mask(String value) {
        if (value == null) return "";
        String v = value.trim();
        if (v.isEmpty()) return "";
        if (v.length() >= 12) {
            return "••••••••••••" + v.substring(v.length() - 4);
        }
        return "••••••••";
    }

    // ---------------------------------------------------------------- 운영용 팩토리 (Android)

    public static KeyVault create(Context context) {
        Context app = context.getApplicationContext();
        SharedPreferences prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        Storage storage = new Storage() {
            @Override
            public String get(String name) {
                return prefs.getString(name, null);
            }

            @Override
            public void put(String name, String value) {
                prefs.edit().putString(name, value).apply();
            }

            @Override
            public void remove(String name) {
                prefs.edit().remove(name).apply();
            }
        };
        return new KeyVault(new AndroidKeystoreCrypto(), storage);
    }

    /** Android Keystore AES-256-GCM 백엔드 */
    private static final class AndroidKeystoreCrypto implements Crypto {

        private SecretKey getOrCreateKey() throws Exception {
            KeyStore keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER);
            keyStore.load(null);
            KeyStore.Entry entry = keyStore.getEntry(KEY_ALIAS, null);
            if (entry instanceof KeyStore.SecretKeyEntry) {
                return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
            }
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER);
            generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build());
            return generator.generateKey();
        }

        @Override
        public byte[] encrypt(byte[] plaintext) throws Exception {
            SecretKey key = getOrCreateKey();
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = cipher.getIV();
            byte[] ciphertext = cipher.doFinal(plaintext);
            byte[] blob = new byte[1 + iv.length + ciphertext.length];
            blob[0] = (byte) iv.length;
            System.arraycopy(iv, 0, blob, 1, iv.length);
            System.arraycopy(ciphertext, 0, blob, 1 + iv.length, ciphertext.length);
            return blob;
        }

        @Override
        public byte[] decrypt(byte[] blob) throws Exception {
            if (blob == null || blob.length < 2) throw new IllegalArgumentException("암호문이 너무 짧아요.");
            int ivLength = blob[0] & 0xff;
            if (ivLength <= 0 || 1 + ivLength >= blob.length) throw new IllegalArgumentException("암호문 형식이 잘못됐어요.");
            byte[] iv = new byte[ivLength];
            System.arraycopy(blob, 1, iv, 0, ivLength);
            byte[] ciphertext = new byte[blob.length - 1 - ivLength];
            System.arraycopy(blob, 1 + ivLength, ciphertext, 0, ciphertext.length);
            SecretKey key = getOrCreateKey();
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            return cipher.doFinal(ciphertext);
        }
    }
}
