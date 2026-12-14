package com.obsidiansecureshield.config;

import com.obsidiansecureshield.security.FieldEncryptor;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

@Configuration
@Slf4j
public class PiiEncryptionConfig {

    @Value("${shield.pii.key}")
    private String piiKey;

    @PostConstruct
    void init() {
        FieldEncryptor.setKey(piiKey);
        if (piiKey.startsWith("bv7RtMjD")) {
            L.warn("Using the built-in demo PII key. Set SHIELD_PII_KEY before any real deployment.");
        }
    }
}
