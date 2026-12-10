package com.example.ledger.customer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    boolean existsByEmail(String email);
    Optional<Customer> findByApiKeyHash(String apiKeyHash);
    boolean existsByEmailAndIdNot(String email, Long id);
}
