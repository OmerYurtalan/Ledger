package com.example.ledger.customer;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    boolean existsByEmail(String email);
    Optional<Customer> findByApiKeyHash(String apiKeyHash);
    boolean existsByEmailAndIdNot(String email, Long id);
}