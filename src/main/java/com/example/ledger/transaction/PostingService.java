package com.example.ledger.transaction;

import com.example.ledger.account.Account;
import com.example.ledger.account.AccountRepository;
import com.example.ledger.common.BusinessRuleException;
import com.example.ledger.common.ErrorCode;
import com.example.ledger.common.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class PostingService {

    private static final Logger log = LoggerFactory.getLogger(PostingService.class);

    private final AccountRepository accounts;
    private final TransactionRepository transactions;

    public PostingService(AccountRepository accounts, TransactionRepository transactions) {
        this.accounts = accounts;
        this.transactions = transactions;
    }

    @Transactional
    public FinancialTransaction post(MovementCommand command) {
        Map<Long, Account> locked = lockInOrder(command);
        FinancialTransaction transaction = switch (command.type()) {
            case DEPOSIT -> applyDeposit(command, locked.get(command.targetAccountId()));
            case WITHDRAW -> applyWithdrawal(command, locked.get(command.sourceAccountId()));
            case TRANSFER -> applyTransfer(command,
                    locked.get(command.sourceAccountId()), locked.get(command.targetAccountId()));
        };
        FinancialTransaction saved = transactions.saveAndFlush(transaction);
        log.info("Posted {} ref={} amount={} {}", saved.getType(), saved.getReferenceNo(),
                saved.getAmount(), saved.getCurrency());
        return saved;
    }

    private Map<Long, Account> lockInOrder(MovementCommand command) {
        List<Long> ids = command.accountIdsInLockOrder();
        Map<Long, Account> byId = new HashMap<>();
        for (Account account : accounts.lockAllByIdIn(ids)) {
            byId.put(account.getId(), account);
        }
        for (Long id : ids) {
            if (!byId.containsKey(id)) {
                throw new ResourceNotFoundException(ErrorCode.ACCOUNT_NOT_FOUND, "Account not found: " + id);
            }
        }
        return byId;
    }

    private FinancialTransaction applyDeposit(MovementCommand command, Account target) {
        target.assertActive();
        target.credit(command.amount());
        return FinancialTransaction.success(command, target.getCurrency(), null, target.getBalance());
    }

    private FinancialTransaction applyWithdrawal(MovementCommand command, Account source) {
        source.assertActive();
        source.debit(command.amount());
        return FinancialTransaction.success(command, source.getCurrency(), source.getBalance(), null);
    }

    private FinancialTransaction applyTransfer(MovementCommand command, Account source, Account target) {
        source.assertActive();
        target.assertActive();
        if (!source.getCurrency().equals(target.getCurrency())) {
            throw new BusinessRuleException(ErrorCode.CURRENCY_MISMATCH,
                    "Cannot transfer between " + source.getCurrency() + " and " + target.getCurrency() + " accounts");
        }
        source.debit(command.amount());
        target.credit(command.amount());
        return FinancialTransaction.success(command, source.getCurrency(), source.getBalance(), target.getBalance());
    }
}
