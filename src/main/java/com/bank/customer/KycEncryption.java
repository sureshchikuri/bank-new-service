package com.bank.customer;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class KycEncryption {
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public KycEncryption(@Value("${BANK_KYC_KEY}") String encodedKey) {
        byte[] bytes = Base64.getDecoder().decode(encodedKey);
        if(bytes.length != 32) throw new IllegalArgumentException("KYC key must be 256 bits");
        key = new SecretKeySpec(bytes,"AES");
    }

    public String encrypt(String value, long userId, String field) {
        try {
            byte[] nonce = new byte[12];
            random.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,key,new GCMParameterSpec(128,nonce));
            cipher.updateAAD((userId+":"+field).getBytes(StandardCharsets.UTF_8));
            byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            return "v1:"+Base64.getEncoder().encodeToString(java.nio.ByteBuffer.allocate(nonce.length+encrypted.length).put(nonce).put(encrypted).array());
        } catch(GeneralSecurityException e) {
            throw new IllegalStateException("KYC encryption failed",e);
        }
    }
}
