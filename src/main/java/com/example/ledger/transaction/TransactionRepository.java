package com.example.ledger.transaction;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.UUID;

public interface TransactionRepository
        extends JpaRepository<FinancialTransaction, Long>, JpaSpecificationExecutor<FinancialTransaction> {

    Optional<FinancialTransaction> findByReferenceNo(UUID referenceNo);

    Optional<FinancialTransaction> findByIdempotencyKey(String idempotencyKey);
}
