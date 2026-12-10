package com.example.ledger.transaction;

import com.example.ledger.account.AccountRepository;
import com.example.ledger.common.ErrorCode;
import com.example.ledger.common.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class TransactionQueryService {

    private final TransactionRepository transactions;
    private final AccountRepository accounts;

    public TransactionQueryService(TransactionRepository transactions, AccountRepository accounts) {
        this.transactions = transactions;
        this.accounts = accounts;
    }

    public TransactionResponse getByReference(UUID referenceNo) {
        return transactions.findByReferenceNo(referenceNo)
                .map(TransactionResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.TRANSACTION_NOT_FOUND,
                        "Transaction not found: " + referenceNo));
    }

    public Page<TransactionResponse> history(TransactionHistoryQuery query) {
        Long accountId = query.accountId();
        if (!accounts.existsById(accountId)) {
            throw new ResourceNotFoundException(ErrorCode.ACCOUNT_NOT_FOUND, "Account not found: " + accountId);
        }

        Specification<FinancialTransaction> spec = Specification
                .where(TransactionSpecifications.involvesAccount(accountId))
                .and(TransactionSpecifications.createdFrom(query.from()))
                .and(TransactionSpecifications.createdBefore(query.to()))
                .and(TransactionSpecifications.ofType(query.type()))
                .and(TransactionSpecifications.withStatus(query.status()))
                .and(TransactionSpecifications.amountAtLeast(query.minAmount()))
                .and(TransactionSpecifications.amountAtMost(query.maxAmount()));

        // "id" as tie-breaker keeps pagination stable when many rows share the same sort value.
        Sort sort = Sort.by(query.direction(), query.sortBy().property()).and(Sort.by(query.direction(), "id"));
        return transactions.findAll(spec, PageRequest.of(query.page(), query.size(), sort))
                .map(tx -> TransactionResponse.from(tx, accountId));
    }
}
