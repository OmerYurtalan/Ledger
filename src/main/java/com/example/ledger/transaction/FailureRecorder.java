package com.example.ledger.transaction;

import com.example.ledger.account.AccountRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FailureRecorder {

    private final AccountRepository accounts;
    private final TransactionRepository transactions;

    public FailureRecorder(AccountRepository accounts, TransactionRepository transactions) {
        this.accounts = accounts;
        this.transactions = transactions;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(MovementCommand command, String reason) {
        accounts.findById(command.primaryAccountId()).ifPresent(account ->
                transactions.saveAndFlush(FinancialTransaction.failed(command, account.getCurrency(), reason)));
    }
}
