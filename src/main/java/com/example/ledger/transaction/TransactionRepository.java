package com.example.ledger.transaction;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface TransactionRepository extends JpaRepository<FinancialTransaction, Long> {

    Optional<FinancialTransaction> findByReferenceNo(UUID referenceNo);

    Optional<FinancialTransaction> findByIdempotencyKey(String idempotencyKey);
}
