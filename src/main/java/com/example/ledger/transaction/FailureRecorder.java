package com.example.ledger.transaction;

import com.example.ledger.account.AccountRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Writes a FAILED row for a rejected money movement, so failed attempts stay in the history.
 * <p>
 * Runs in its own transaction (REQUIRES_NEW): the posting that failed has been rolled back, the
 * failure record must still be committed. Recording is best effort: if it fails, the caller must
 * still see the original business error, so the problem is only logged.
 */
@Service
public class FailureRecorder {

    private static final Logger log = LoggerFactory.getLogger(FailureRecorder.class);

    private final AccountRepository accounts;
    private final TransactionRepository transactions;
    private final TransactionTemplate newTransaction;

    public FailureRecorder(AccountRepository accounts, TransactionRepository transactions,
                           PlatformTransactionManager transactionManager) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void recordQuietly(MovementCommand command, String reason) {
        try {
            newTransaction.executeWithoutResult(status ->
                    accounts.findById(command.primaryAccountId()).ifPresent(account ->
                            transactions.saveAndFlush(
                                    FinancialTransaction.failed(command, account.getCurrency(), reason))));
        } catch (RuntimeException recordingError) {
            log.warn("Could not record failed {} attempt: {}", command.type(), recordingError.getMessage());
        }
    }
}
