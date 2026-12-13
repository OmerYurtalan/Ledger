package com.example.ledger.transaction;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "transactions")
@Immutable
public class FinancialTransaction {

    private static final int SCALE = 4;
    private static final int MAX_REASON_LENGTH = 255;

    /** Sequence ids (fetched 50 at a time) let Hibernate batch INSERTs; IDENTITY would force one per row. */
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "transactions_id")
    @SequenceGenerator(name = "transactions_id", sequenceName = "transactions_id_seq", allocationSize = 50)
    private Long id;

    @Column(name = "reference_no", nullable = false, updatable = false, unique = true)
    private UUID referenceNo;

    @Column(name = "idempotency_key", updatable = false, length = 64)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 10)
    private TransactionType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 10)
    private TransactionStatus status;

    @Column(name = "source_account_id", updatable = false)
    private Long sourceAccountId;

    @Column(name = "target_account_id", updatable = false)
    private Long targetAccountId;

    @Column(nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "source_balance_after", updatable = false, precision = 19, scale = 4)
    private BigDecimal sourceBalanceAfter;

    @Column(name = "target_balance_after", updatable = false, precision = 19, scale = 4)
    private BigDecimal targetBalanceAfter;

    @Column(name = "failure_reason", updatable = false, length = 255)
    private String failureReason;

    /** Who started the movement ("admin" or "customer:<id>"); part of the audit trail. */
    @Column(name = "initiated_by", updatable = false, length = 32)
    private String initiatedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected FinancialTransaction() {
    }

    private FinancialTransaction(MovementCommand command, String currency, TransactionStatus status,
                                 BigDecimal sourceBalanceAfter, BigDecimal targetBalanceAfter, String failureReason) {
        this.referenceNo = UUID.randomUUID();
        this.idempotencyKey = command.idempotencyKey();
        this.type = command.type();
        this.status = status;
        this.sourceAccountId = command.sourceAccountId();
        this.targetAccountId = command.targetAccountId();
        this.amount = command.amount().setScale(SCALE, RoundingMode.UNNECESSARY);
        this.currency = currency;
        this.sourceBalanceAfter = sourceBalanceAfter;
        this.targetBalanceAfter = targetBalanceAfter;
        this.failureReason = failureReason;
        this.initiatedBy = command.initiatedBy();
        this.createdAt = Instant.now();
    }

    public static FinancialTransaction success(MovementCommand command, String currency,
                                               BigDecimal sourceBalanceAfter, BigDecimal targetBalanceAfter) {
        return new FinancialTransaction(command, currency, TransactionStatus.SUCCESS,
                sourceBalanceAfter, targetBalanceAfter, null);
    }

    public static FinancialTransaction failed(MovementCommand command, String currency, String reason) {
        String trimmed = reason.length() > MAX_REASON_LENGTH ? reason.substring(0, MAX_REASON_LENGTH) : reason;
        return new FinancialTransaction(command, currency, TransactionStatus.FAILED, null, null, trimmed);
    }

    /** True when this stored transaction describes exactly the given command (used for idempotent replays). */
    public boolean matches(MovementCommand command) {
        return type == command.type()
                && Objects.equals(sourceAccountId, command.sourceAccountId())
                && Objects.equals(targetAccountId, command.targetAccountId())
                && amount.compareTo(command.amount()) == 0;
    }

    /** Balance of the given account right after this transaction, or null if it was not affected. */
    public BigDecimal balanceAfterFor(Long accountId) {
        if (accountId.equals(sourceAccountId)) {
            return sourceBalanceAfter;
        }
        if (accountId.equals(targetAccountId)) {
            return targetBalanceAfter;
        }
        return null;
    }

    public Long getId() { return id; }
    public UUID getReferenceNo() { return referenceNo; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public TransactionType getType() { return type; }
    public TransactionStatus getStatus() { return status; }
    public Long getSourceAccountId() { return sourceAccountId; }
    public Long getTargetAccountId() { return targetAccountId; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public BigDecimal getSourceBalanceAfter() { return sourceBalanceAfter; }
    public BigDecimal getTargetBalanceAfter() { return targetBalanceAfter; }
    public String getFailureReason() { return failureReason; }
    public String getInitiatedBy() { return initiatedBy; }
    public Instant getCreatedAt() { return createdAt; }
}
