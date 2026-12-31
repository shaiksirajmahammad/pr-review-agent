package com.siraj.pr_review_agent.webhook;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Checks that a webhook delivery really comes from GitHub. GitHub signs each delivery with
 * the webhook secret: {@code X-Hub-Signature-256: sha256=HMAC_SHA256(secret, body)}.
 * Without a configured secret, personal-token mode accepts every delivery (handy for local
 * testing), but GitHub App mode refuses them all: the app is public, so anyone could otherwise
 * trigger reviews and use up the Gemini quota.
 */
@Component
public class WebhookSignatureVerifier {

    private static final Logger log = LoggerFactory.getLogger(WebhookSignatureVerifier.class);
    private static final String PREFIX = "sha256=";

    private final byte[] secret;
    private final boolean acceptUnsigned;

    public WebhookSignatureVerifier(@Value("${github.webhook-secret:}") String secret,
                                    @Value("${github.app-id:}") String appId) {
        this.acceptUnsigned = appId == null || appId.isBlank();
        if (secret == null || secret.isBlank()) {
            this.secret = null;
            log.warn("GITHUB_WEBHOOK_SECRET is not set: webhook deliveries are {}", acceptUnsigned
                    ? "accepted without a signature check" : "refused, because GitHub App mode needs the secret");
        } else {
            this.secret = secret.getBytes(StandardCharsets.UTF_8);
        }
    }

    public boolean isValid(byte[] body, String signatureHeader) {
        if (secret == null) {
            return acceptUnsigned;
        }
        if (signatureHeader == null || !signatureHeader.startsWith(PREFIX)) {
            return false;
        }
        String expected = PREFIX + HexFormat.of().formatHex(hmacSha256(body));
        // Constant-time comparison, so the signature can't be guessed byte by byte from timing.
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                signatureHeader.getBytes(StandardCharsets.UTF_8));
    }

    private byte[] hmacSha256(byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return mac.doFinal(body);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is not available", e);
        }
    }
}
