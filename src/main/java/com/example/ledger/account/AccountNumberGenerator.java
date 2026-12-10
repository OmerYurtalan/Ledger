package com.example.ledger.account;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;

/** Generates "TR" + 24 random digits. Uniqueness is enforced by the caller and by a DB constraint. */
@Component
public class AccountNumberGenerator {

    private final SecureRandom random = new SecureRandom();

    public String next() {
        StringBuilder sb = new StringBuilder("TR");
        for (int i = 0; i < 24; i++) {
            sb.append(random.nextInt(10));
        }
        return sb.toString();
    }
}
