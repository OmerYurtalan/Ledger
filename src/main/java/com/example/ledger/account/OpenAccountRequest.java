package com.example.ledger.account;

import jakarta.validation.constraints.Pattern;

public record OpenAccountRequest(
        @Pattern(regexp = "TRY|USD|EUR|GBP", message = "currency must be one of TRY, USD, EUR, GBP")
        String currency) {
}
