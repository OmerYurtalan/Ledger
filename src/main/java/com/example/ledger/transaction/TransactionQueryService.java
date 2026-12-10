package com.example.ledger.transaction;

import com.example.ledger.account.AccountRepository;
import com.example.ledger.common.ErrorCode;
import com.example.ledger.common.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class TransactionQueryService {

    private final TransactionRepository transactions;
    private final TransactionHistoryRepository history;
    private final AccountRepository accounts;

    public TransactionQueryService(TransactionRepository transactions, TransactionHistoryRepository history,
                                   AccountRepository accounts) {
        this.transactions = transactions;
        this.history = history;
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
        return history.find(query);
    }
}
