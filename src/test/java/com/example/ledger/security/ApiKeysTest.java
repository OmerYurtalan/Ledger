package com.example.ledger.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ApiKeysTest {

    @Test
    void generatedKeysAreUniqueAndPrefixed() {
        String first = ApiKeys.generate();
        String second = ApiKeys.generate();

        assertThat(first).startsWith("lk_").hasSizeGreaterThan(40);
        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void hashIsDeterministic64HexAndNeverTheKeyItself() {
        String key = ApiKeys.generate();

        String hash = ApiKeys.hash(key);

        assertThat(hash).hasSize(64).matches("[0-9a-f]+");
        assertThat(hash).isEqualTo(ApiKeys.hash(key));
        assertThat(hash).isNotEqualTo(key);
        assertThat(ApiKeys.hash("a")).isNotEqualTo(ApiKeys.hash("b"));
    }
}
