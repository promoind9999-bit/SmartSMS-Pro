package com.smartsms.pro.backup;

import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.spec.KeySpec;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

public class SmsCryptoHelper {

    private static final String PREFIX = "ENC1:";
    private static final byte[] FIXED_SALT = "SmartSMS_Pro_Vault_Salt_2026_SL".getBytes(StandardCharsets.UTF_8);
    private static final int ITERATIONS = 10000;
    private static final int KEY_LENGTH = 256;
    private static final int GCM_IV_LENGTH = 12;
    private static final int GCM_TAG_LENGTH = 128;

    private final SecretKeySpec secretKey;
    private final SecureRandom secureRandom = new SecureRandom();

    public SmsCryptoHelper(String password) throws Exception {
        if (password == null || password.trim().isEmpty()) {
            throw new IllegalArgumentException("Vault password cannot be empty");
        }
        SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        KeySpec spec = new PBEKeySpec(password.trim().toCharArray(), FIXED_SALT, ITERATIONS, KEY_LENGTH);
        SecretKey tmp = factory.generateSecret(spec);
        this.secretKey = new SecretKeySpec(tmp.getEncoded(), "AES");
    }

    public String encrypt(String plainText) throws Exception {
        if (plainText == null) plainText = "";
        byte[] iv = new byte[GCM_IV_LENGTH];
        secureRandom.nextBytes(iv);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        GCMParameterSpec paramSpec = new GCMParameterSpec(GCM_TAG_LENGTH, iv);
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, paramSpec);

        byte[] cipherBytes = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));
        String ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP);
        String ctB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP);
        return PREFIX + ivB64 + ":" + ctB64;
    }

    public String decrypt(String storedText) throws Exception {
        if (storedText == null) return "";
        if (!storedText.startsWith(PREFIX)) {
            // Backward compatibility for any unencrypted legacy rows
            return storedText;
        }
        String payload = storedText.substring(PREFIX.length());
        String[] parts = payload.split(":", 2);
        if (parts.length != 2) {
            throw new IllegalArgumentException("Corrupted encrypted format");
        }

        byte[] iv = Base64.decode(parts[0], Base64.NO_WRAP);
        byte[] cipherBytes = Base64.decode(parts[1], Base64.NO_WRAP);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        GCMParameterSpec paramSpec = new GCMParameterSpec(GCM_TAG_LENGTH, iv);
        cipher.init(Cipher.DECRYPT_MODE, secretKey, paramSpec);

        byte[] plainBytes = cipher.doFinal(cipherBytes);
        return new String(plainBytes, StandardCharsets.UTF_8);
    }

    public static boolean isEncrypted(String text) {
        return text != null && text.startsWith(PREFIX);
    }
}
