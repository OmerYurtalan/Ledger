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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Applies money movements inside one database transaction. Every involved account row is locked
 * (SELECT ... FOR UPDATE) in ascending id order before any balance is read, so concurrent postings
 * on the same accounts are serialized and can never deadlock each other.
 */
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
        Map<Long, Account> locked = lockInOrder(command.accountIdsInLockOrder());
        FinancialTransaction saved = transactions.saveAndFlush(apply(command, locked));
        log.info("Posted {} ref={} amount={} {}", saved.getType(), saved.getReferenceNo(),
                saved.getAmount(), saved.getCurrency());
        return saved;
    }

    /**
     * All-or-nothing: locks every account of the batch once (still in ascending order), applies the
     * items one after another and inserts all rows with JDBC batching. If any item breaks a business
     * rule the whole batch is rolled back and the failing item is reported.
     */
    @Transactional
    public List<FinancialTransaction> postAll(List<MovementCommand> commands) {
        List<Long> ids = commands.stream()
                .flatMap(command -> command.accountIdsInLockOrder().stream())
                .distinct()
                .sorted()
                .toList();
        Map<Long, Account> locked = lockInOrder(ids);

        List<FinancialTransaction> posted = new ArrayList<>(commands.size());
        for (int index = 0; index < commands.size(); index++) {
            try {
                posted.add(apply(commands.get(index), locked));
            } catch (BusinessRuleException ex) {
                throw new BatchItemRejectedException(index, ex);
            }
        }
        List<FinancialTransaction> saved = transactions.saveAllAndFlush(posted);
        log.info("Posted batch of {} movements over {} accounts", saved.size(), ids.size());
        return saved;
    }

    private FinancialTransaction apply(MovementCommand command, Map<Long, Account> locked) {
        return switch (command.type()) {
            case DEPOSIT -> applyDeposit(command, locked.get(command.targetAccountId()));
            case WITHDRAW -> applyWithdrawal(command, locked.get(command.sourceAccountId()));
            case TRANSFER -> applyTransfer(command,
                    locked.get(command.sourceAccountId()), locked.get(command.targetAccountId()));
        };
    }

    private Map<Long, Account> lockInOrder(List<Long> ids) {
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
