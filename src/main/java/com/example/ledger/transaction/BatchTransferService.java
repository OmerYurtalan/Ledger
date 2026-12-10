package com.example.ledger.transaction;

import com.example.ledger.common.ApiException;
import com.example.ledger.common.ConflictException;
import com.example.ledger.common.ErrorCode;
import com.example.ledger.common.InvalidRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Bulk transfers (e.g. payroll). Two modes:
 * <ul>
 *   <li><b>atomic</b>: one database transaction, one lock round-trip for all accounts, rows inserted
 *       with JDBC batching. Any rejected item rolls everything back.</li>
 *   <li><b>independent</b>: each item is a normal transfer in its own transaction; the response
 *       reports success or failure per item.</li>
 * </ul>
 * With an Idempotency-Key, item i uses the derived key {@code <key>:<i>}, so a repeated batch
 * request returns the stored results instead of moving money twice.
 */
@Service
public class BatchTransferService {

    public static final int MAX_ITEMS = 100;
    static final int MAX_BATCH_KEY_LENGTH = MovementCommand.MAX_IDEMPOTENCY_KEY_LENGTH - 4;
    private static final Logger log = LoggerFactory.getLogger(BatchTransferService.class);

    private final PostingService posting;
    private final MoneyMovementService movements;
    private final FailureRecorder failureRecorder;
    private final TransactionRepository transactions;
    private final LockConflictRetrier retrier;

    public BatchTransferService(PostingService posting, MoneyMovementService movements,
                                FailureRecorder failureRecorder, TransactionRepository transactions,
                                LockConflictRetrier retrier) {
        this.posting = posting;
        this.movements = movements;
        this.failureRecorder = failureRecorder;
        this.transactions = transactions;
        this.retrier = retrier;
    }

    public BatchTransferResult execute(List<MovementCommand> transfers, boolean atomic, String idempotencyKey) {
        if (transfers.isEmpty() || transfers.size() > MAX_ITEMS) {
            throw new InvalidRequestException(ErrorCode.VALIDATION_ERROR,
                    "A batch must contain 1-" + MAX_ITEMS + " transfers");
        }
        List<MovementCommand> commands = withItemKeys(transfers, idempotencyKey);
        commands.forEach(MovementCommand::validate);
        return atomic ? executeAtomically(commands) : executeIndependently(commands);
    }

    private BatchTransferResult executeAtomically(List<MovementCommand> commands) {
        BatchTransferResult replay = replayIfAlreadyPosted(commands);
        if (replay != null) {
            return replay;
        }
        try {
            List<FinancialTransaction> saved = retrier.run("BATCH_TRANSFER", () -> posting.postAll(commands));
            List<BatchTransferResult.Item> items = IntStream.range(0, saved.size())
                    .mapToObj(i -> BatchTransferResult.Item.success(i, saved.get(i)))
                    .toList();
            return BatchTransferResult.of(true, false, items);
        } catch (DataIntegrityViolationException ex) {
            // A concurrent request with the same key won the race; its rows are committed now.
            BatchTransferResult winner = replayIfAlreadyPosted(commands);
            if (winner == null) {
                throw ex;
            }
            return winner;
        } catch (BatchItemRejectedException ex) {
            // The batch did not happen, so the attempt is recorded without its key: a corrected retry may reuse it.
            failureRecorder.recordQuietly(commands.get(ex.getIndex()).withIdempotencyKey(null), ex.getMessage());
            throw ex;
        }
    }

    private BatchTransferResult executeIndependently(List<MovementCommand> commands) {
        List<BatchTransferResult.Item> items = new ArrayList<>(commands.size());
        boolean allReplayed = true;
        for (int index = 0; index < commands.size(); index++) {
            try {
                MovementResult result = movements.execute(commands.get(index));
                allReplayed &= result.replayed();
                items.add(BatchTransferResult.Item.success(index, result.transaction()));
            } catch (ApiException ex) {
                allReplayed = false;
                items.add(BatchTransferResult.Item.failure(index, ex.getCode().name(), ex.getMessage()));
            }
        }
        BatchTransferResult result = BatchTransferResult.of(false, allReplayed, items);
        log.info("Independent batch finished: {} succeeded, {} failed", result.succeeded(), result.failed());
        return result;
    }

    /** All items already stored under their derived keys: return them. Some but not all: the key was misused. */
    private BatchTransferResult replayIfAlreadyPosted(List<MovementCommand> commands) {
        List<String> keys = commands.stream().map(MovementCommand::idempotencyKey).toList();
        if (keys.getFirst() == null) {
            return null;
        }
        Map<String, FinancialTransaction> stored = transactions.findByIdempotencyKeyIn(keys).stream()
                .collect(Collectors.toMap(FinancialTransaction::getIdempotencyKey, Function.identity()));
        if (stored.isEmpty()) {
            return null;
        }
        List<BatchTransferResult.Item> items = new ArrayList<>(commands.size());
        for (int index = 0; index < commands.size(); index++) {
            FinancialTransaction existing = stored.get(keys.get(index));
            if (existing == null || !existing.matches(commands.get(index))) {
                throw new ConflictException(ErrorCode.IDEMPOTENCY_KEY_REUSED,
                        "Idempotency-Key was already used with a different batch");
            }
            items.add(BatchTransferResult.Item.success(index, existing));
        }
        return BatchTransferResult.of(true, true, items);
    }

    private static List<MovementCommand> withItemKeys(List<MovementCommand> transfers, String key) {
        if (key == null) {
            return transfers;
        }
        if (key.isBlank() || key.length() > MAX_BATCH_KEY_LENGTH) {
            throw new InvalidRequestException(ErrorCode.INVALID_IDEMPOTENCY_KEY,
                    "Idempotency-Key of a batch must be 1-" + MAX_BATCH_KEY_LENGTH + " characters");
        }
        return IntStream.range(0, transfers.size())
                .mapToObj(i -> transfers.get(i).withIdempotencyKey(key + ":" + i))
                .toList();
    }
}
