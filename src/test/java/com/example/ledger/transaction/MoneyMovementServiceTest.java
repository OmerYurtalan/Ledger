package com.example.ledger.transaction;

import com.example.ledger.common.AccountBusyException;
import com.example.ledger.common.BusinessRuleException;
import com.example.ledger.common.ConflictException;
import com.example.ledger.common.ErrorCode;
import com.example.ledger.common.InvalidRequestException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MoneyMovementServiceTest {

    private static final BigDecimal HUNDRED = new BigDecimal("100.00");

    @Mock
    private PostingService posting;
    @Mock
    private FailureRecorder failureRecorder;
    @Mock
    private TransactionRepository transactions;

    private MoneyMovementService service;

    @BeforeEach
    void setUp() {
        service = new MoneyMovementService(posting, failureRecorder, transactions,
                new PostingRetryProperties(3, Duration.ZERO));
    }

    private static FinancialTransaction stored(MovementCommand command) {
        return FinancialTransaction.success(command, "TRY", HUNDRED, HUNDRED);
    }

    @Test
    void withoutKeyTheMovementIsPostedDirectly() {
        MovementCommand command = MovementCommand.deposit(1L, HUNDRED, null);
        FinancialTransaction tx = stored(command);
        when(posting.post(command)).thenReturn(tx);

        MovementResult result = service.execute(command);

        assertThat(result.replayed()).isFalse();
        assertThat(result.transaction()).isSameAs(tx);
        verifyNoInteractions(transactions);
    }

    @Test
    void knownKeyWithSamePayloadReplaysTheStoredTransactionWithoutPosting() {
        MovementCommand command = MovementCommand.transfer(1L, 2L, HUNDRED, "key-1");
        FinancialTransaction existing = stored(command);
        when(transactions.findByIdempotencyKey("key-1")).thenReturn(Optional.of(existing));

        MovementResult result = service.execute(command);

        assertThat(result.replayed()).isTrue();
        assertThat(result.transaction()).isSameAs(existing);
        verifyNoInteractions(posting);
    }

    @Test
    void knownKeyWithDifferentPayloadIsAConflict() {
        FinancialTransaction existing = stored(MovementCommand.transfer(1L, 2L, HUNDRED, "key-1"));
        when(transactions.findByIdempotencyKey("key-1")).thenReturn(Optional.of(existing));

        MovementCommand different = MovementCommand.transfer(1L, 2L, new BigDecimal("200.00"), "key-1");

        assertThatThrownBy(() -> service.execute(different))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED));
        verifyNoInteractions(posting);
    }

    @Test
    void businessFailureIsRecordedAndRethrown() {
        MovementCommand command = MovementCommand.withdraw(1L, HUNDRED, null);
        BusinessRuleException failure = new BusinessRuleException(ErrorCode.INSUFFICIENT_FUNDS, "no money");
        when(posting.post(command)).thenThrow(failure);

        assertThatThrownBy(() -> service.execute(command)).isSameAs(failure);

        verify(failureRecorder).record(command, "no money");
    }

    @Test
    void failureToRecordTheFailureNeverMasksTheBusinessError() {
        MovementCommand command = MovementCommand.withdraw(1L, HUNDRED, null);
        BusinessRuleException failure = new BusinessRuleException(ErrorCode.INSUFFICIENT_FUNDS, "no money");
        when(posting.post(command)).thenThrow(failure);
        doThrow(new DataIntegrityViolationException("dup")).when(failureRecorder).record(command, "no money");

        assertThatThrownBy(() -> service.execute(command)).isSameAs(failure);
    }

    @Test
    void losingARaceOnTheSameKeyReturnsTheWinnersResult() {
        MovementCommand command = MovementCommand.transfer(1L, 2L, HUNDRED, "key-1");
        FinancialTransaction winner = stored(command);
        when(transactions.findByIdempotencyKey("key-1")).thenReturn(Optional.empty(), Optional.of(winner));
        when(posting.post(command)).thenThrow(new DataIntegrityViolationException("duplicate key"));

        MovementResult result = service.execute(command);

        assertThat(result.replayed()).isTrue();
        assertThat(result.transaction()).isSameAs(winner);
    }

    @Test
    void integrityViolationWithoutKeyIsPropagated() {
        MovementCommand command = MovementCommand.deposit(1L, HUNDRED, null);
        when(posting.post(command)).thenThrow(new DataIntegrityViolationException("boom"));

        assertThatThrownBy(() -> service.execute(command)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void transferToTheSameAccountIsRejectedBeforeAnythingElseHappens() {
        MovementCommand command = MovementCommand.transfer(5L, 5L, HUNDRED, null);

        assertThatThrownBy(() -> service.execute(command))
                .isInstanceOfSatisfying(InvalidRequestException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.SAME_ACCOUNT_TRANSFER));
        verifyNoInteractions(posting, transactions, failureRecorder);
    }

    @Test
    void blankOrOversizedIdempotencyKeysAreRejected() {
        assertThatThrownBy(() -> service.execute(MovementCommand.deposit(1L, HUNDRED, " ")))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.execute(MovementCommand.deposit(1L, HUNDRED, "k".repeat(65))))
                .isInstanceOf(InvalidRequestException.class);
        verify(posting, never()).post(any());
    }

    @Test
    void lockConflictIsRetriedInAFreshTransactionUntilItSucceeds() {
        MovementCommand command = MovementCommand.transfer(1L, 2L, HUNDRED, null);
        FinancialTransaction tx = stored(command);
        when(posting.post(command))
                .thenThrow(new CannotAcquireLockException("lock timeout"))
                .thenThrow(new CannotAcquireLockException("deadlock"))
                .thenReturn(tx);

        MovementResult result = service.execute(command);

        assertThat(result.transaction()).isSameAs(tx);
        verify(posting, times(3)).post(command);
        verifyNoInteractions(failureRecorder);
    }

    @Test
    void persistentLockConflictEndsAsAccountBusyWithoutRecordingAFailure() {
        MovementCommand command = MovementCommand.withdraw(1L, HUNDRED, "key-busy");
        when(transactions.findByIdempotencyKey("key-busy")).thenReturn(Optional.empty());
        when(posting.post(command)).thenThrow(new CannotAcquireLockException("lock timeout"));

        assertThatThrownBy(() -> service.execute(command))
                .isInstanceOf(AccountBusyException.class)
                .extracting("code").isEqualTo(ErrorCode.ACCOUNT_BUSY);

        verify(posting, times(3)).post(command);
        // Nothing was written, so the client may safely retry with the same Idempotency-Key.
        verifyNoInteractions(failureRecorder);
    }

    @Test
    void businessErrorsAreNeverRetried() {
        MovementCommand command = MovementCommand.withdraw(1L, HUNDRED, null);
        when(posting.post(command))
                .thenThrow(new BusinessRuleException(ErrorCode.INSUFFICIENT_FUNDS, "Insufficient funds"));

        assertThatThrownBy(() -> service.execute(command)).isInstanceOf(BusinessRuleException.class);

        verify(posting, times(1)).post(command);
    }
}
