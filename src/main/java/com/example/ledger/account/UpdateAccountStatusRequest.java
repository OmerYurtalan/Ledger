package com.example.ledger.account;

import jakarta.validation.constraints.NotNull;

public record UpdateAccountStatusRequest(@NotNull Boolean active) {
}
