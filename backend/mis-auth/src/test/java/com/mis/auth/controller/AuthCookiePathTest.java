package com.mis.auth.controller;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AuthCookiePathTest {

    @Test
    void normalizePublicPrefix_allowsKnownBases() {
        assertEquals("/mis", AuthController.normalizePublicPrefix("/mis"));
        assertEquals("/mis", AuthController.normalizePublicPrefix("/mis/"));
        assertEquals("/ai-askdata-client", AuthController.normalizePublicPrefix("/ai-askdata-client"));
        assertEquals("/ai-askdata-client", AuthController.normalizePublicPrefix("/ai-askdata-client/"));
        assertEquals("/display-helper-client", AuthController.normalizePublicPrefix("/display-helper-client"));
        assertEquals("/display-helper-client", AuthController.normalizePublicPrefix("/display-helper-client/"));
    }

    @Test
    void normalizePublicPrefix_rejectsUnknownOrBlank() {
        assertNull(AuthController.normalizePublicPrefix(null));
        assertNull(AuthController.normalizePublicPrefix(""));
        assertNull(AuthController.normalizePublicPrefix("/"));
        assertNull(AuthController.normalizePublicPrefix("/other"));
        assertNull(AuthController.normalizePublicPrefix("https://evil.example"));
    }

    @Test
    void normalizePublicPrefix_takesFirstWhenCommaSeparated() {
        assertEquals("/ai-askdata-client",
                AuthController.normalizePublicPrefix("/ai-askdata-client, /mis"));
    }
}
