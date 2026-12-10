package com.example.ledger.transaction;

import com.example.ledger.account.Account;
import com.example.ledger.account.AccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FailureRecorderTest {

    private static final MovementCommand WITHDRAW = MovementCommand.withdraw(7L, new BigDecimal("50.00"), "k");

    @Mock
    private AccountRepository accounts;
    @Mock
    private TransactionRepository transactions;
    @Mock
    private PlatformTransactionManager transactionManager;

    private FailureRecorder recorder;

    @BeforeEach
    void setUp() {
        recorder = new FailureRecorder(accounts, transactions, transactionManager);
    }

    @Test
    void storesAFailedRowInTheAccountsCurrency() {
        when(accounts.findById(7L)).thenReturn(Optional.of(new Account(1L, "TR1", "EUR")));

        recorder.recordQuietly(WITHDRAW, "Insufficient funds");

        ArgumentCaptor<FinancialTransaction> saved = ArgumentCaptor.forClass(FinancialTransaction.class);
        verify(transactions).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo(TransactionStatus.FAILED);
        assertThat(saved.getValue().getCurrency()).isEqualTo("EUR");
        assertThat(saved.getValue().getFailureReason()).isEqualTo("Insufficient funds");
    }

    @Test
    void unknownAccountIsSkipped() {
        when(accounts.findById(7L)).thenReturn(Optional.empty());

        recorder.recordQuietly(WITHDRAW, "Account not found");

        verify(transactions, never()).saveAndFlush(any());
    }

    @Test
    void aRecordingErrorIsSwallowedSoItNeverMasksTheBusinessError() {
        when(accounts.findById(7L)).thenReturn(Optional.of(new Account(1L, "TR1", "TRY")));
        when(transactions.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate key"));

        assertThatCode(() -> recorder.recordQuietly(WITHDRAW, "Insufficient funds")).doesNotThrowAnyException();
    }
}
