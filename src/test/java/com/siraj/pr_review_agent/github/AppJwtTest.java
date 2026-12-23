package com.siraj.pr_review_agent.github;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppJwtTest {

    static KeyPair keys;

    @BeforeAll
    static void generateKeys() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keys = generator.generateKeyPair();
    }

    /** What GitHub hands out: a PKCS#1 "RSA PRIVATE KEY" PEM. */
    static String pkcs1Pem(PrivateKey key) {
        byte[] pkcs8 = key.getEncoded();
        // For a 2048-bit key, Java's PKCS#8 wrapper is 26 bytes, followed by the PKCS#1 key.
        assertEquals(0x04, pkcs8[22]);
        byte[] pkcs1 = Arrays.copyOfRange(pkcs8, 26, pkcs8.length);
        return "-----BEGIN RSA PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(pkcs1)
                + "\n-----END RSA PRIVATE KEY-----\n";
    }

    @Test
    void readsGitHubsPkcs1KeyFile() {
        PrivateKey parsed = AppJwt.parsePrivateKey(pkcs1Pem(keys.getPrivate()));

        assertArrayEquals(keys.getPrivate().getEncoded(), parsed.getEncoded());
    }

    @Test
    void readsPkcs8AndEscapedNewlines() {
        String pkcs8 = "-----BEGIN PRIVATE KEY-----\\n"
                + Base64.getEncoder().encodeToString(keys.getPrivate().getEncoded())
                + "\\n-----END PRIVATE KEY-----";

        assertArrayEquals(keys.getPrivate().getEncoded(), AppJwt.parsePrivateKey(pkcs8).getEncoded());
    }

    @Test
    void rejectsSomethingThatIsNotAKey() {
        assertThrows(IllegalArgumentException.class, () -> AppJwt.parsePrivateKey("not a key"));
    }

    @Test
    void createsAValidSignedJwt() throws Exception {
        Instant now = Instant.parse("2026-12-20T12:00:00Z");

        String jwt = AppJwt.create("123456", keys.getPrivate(), now);

        String[] parts = jwt.split("\\.");
        assertEquals(3, parts.length);
        String header = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        assertEquals("{\"alg\":\"RS256\",\"typ\":\"JWT\"}", header);
        long epoch = now.getEpochSecond();
        assertEquals("{\"iat\":" + (epoch - 60) + ",\"exp\":" + (epoch + 540) + ",\"iss\":\"123456\"}", payload);

        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(keys.getPublic());
        verifier.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
        assertTrue(verifier.verify(Base64.getUrlDecoder().decode(parts[2])));
    }
}
