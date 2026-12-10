package com.codetutor.github;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class GitHubWebhookControllerTest {

    // Example from GitHub's "Validating webhook deliveries" documentation.
    private static final String SECRET = "It's a Secret to Everybody";
    private static final byte[] BODY = "Hello, World!".getBytes(StandardCharsets.UTF_8);
    private static final String SIGNATURE = "sha256=757107ea0eb2509fc211221cce984b8a37570b6d7586c22c46f4379c8b043e17";

    @Test
    void acceptsOnlyAValidSignature() {
        assertThat(GitHubWebhookController.validSignature(SECRET, BODY, SIGNATURE)).isTrue();
        assertThat(GitHubWebhookController.validSignature(SECRET, "Hello, World?".getBytes(), SIGNATURE)).isFalse();
        assertThat(GitHubWebhookController.validSignature("wrong", BODY, SIGNATURE)).isFalse();
        assertThat(GitHubWebhookController.validSignature(SECRET, BODY, null)).isFalse();
        assertThat(GitHubWebhookController.validSignature(SECRET, BODY, "sha256=zz")).isFalse();
        assertThat(GitHubWebhookController.validSignature("", BODY, SIGNATURE)).isFalse(); // no secret: fail closed
    }
}
