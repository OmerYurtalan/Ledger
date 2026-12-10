package com.example.ledger.customer;

/** The plain API key, returned exactly once when it is issued. */
public record IssuedApiKey(Long customerId, String apiKey) {
}
