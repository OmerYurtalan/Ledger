package com.example.ledger.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AdminKeyCheckTest {

    private static final String STRONG = "x".repeat(ApiKeyAuthFilter.MIN_PRODUCTION_KEY_LENGTH);

    @Test
    void productionRefusesTheLocalDefaultKey() {
        assertThatThrownBy(() -> ApiKeyAuthFilter.checkAdminKey(ApiKeyAuthFilter.DEV_DEFAULT_KEY, true))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void productionRefusesShortKeys() {
        assertThatThrownBy(() -> ApiKeyAuthFilter.checkAdminKey("short-key", true))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void productionAcceptsAStrongKey() {
        assertThatCode(() -> ApiKeyAuthFilter.checkAdminKey(STRONG, true)).doesNotThrowAnyException();
    }

    @Test
    void localDevelopmentStillStartsWithTheDefaultKey() {
        assertThatCode(() -> ApiKeyAuthFilter.checkAdminKey(ApiKeyAuthFilter.DEV_DEFAULT_KEY, false))
                .doesNotThrowAnyException();
    }

    @Test
    void blankKeyIsAlwaysRejected() {
        assertThatThrownBy(() -> ApiKeyAuthFilter.checkAdminKey(" ", false))
                .isInstanceOf(IllegalStateException.class);
    }
}
