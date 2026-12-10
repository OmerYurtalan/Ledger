package com.example.ledger.customer;

import java.time.Instant;

public record CustomerResponse(Long id, String fullName, String email, Instant createdAt, Instant updatedAt) {

    public static CustomerResponse from(Customer c) {
        return new CustomerResponse(c.getId(), c.getFullName(), c.getEmail(), c.getCreatedAt(), c.getUpdatedAt());
    }
}
