package com.example.ledger.report;

import com.example.ledger.account.Account;
import com.example.ledger.account.AccountRepository;
import com.example.ledger.common.ErrorCode;
import com.example.ledger.common.InvalidRequestException;
import com.example.ledger.common.ResourceNotFoundException;
import com.example.ledger.report.ReportDtos.AccountFlowTotals;
import com.example.ledger.report.ReportDtos.AccountStatement;
import com.example.ledger.report.ReportDtos.FailureReasonCount;
import com.example.ledger.report.ReportDtos.FlowSummary;
import com.example.ledger.report.ReportDtos.PeriodicReport;
import com.example.ledger.report.ReportDtos.StatusStats;
import com.example.ledger.transaction.TransactionStatus;
import com.example.ledger.transaction.TransactionType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@Service
@Transactional(readOnly = true)
public class ReportService {

    private static final int DEFAULT_RANGE_DAYS = 30;
    private static final int TOP_FAILURE_REASONS = 10;
    private static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}");

    private final ReportRepository reports;
    private final AccountRepository accounts;
    private final Clock clock;

    public ReportService(ReportRepository reports, AccountRepository accounts, Clock clock) {
        this.reports = reports;
        this.accounts = accounts;
        this.clock = clock;
    }

    public FlowSummary summary(Instant from, Instant to, String currency) {
        DateRange range = DateRange.resolve(from, to, clock);
        requireCurrency(currency);
        Map<TransactionType, BigDecimal> totals = reports.successfulTotalsByType(currency, range.from(), range.to());
        BigDecimal inflow = totals.getOrDefault(TransactionType.DEPOSIT, BigDecimal.ZERO);
        BigDecimal outflow = totals.getOrDefault(TransactionType.WITHDRAW, BigDecimal.ZERO);
        BigDecimal transfers = totals.getOrDefault(TransactionType.TRANSFER, BigDecimal.ZERO);
        return new FlowSummary(range.from(), range.to(), currency, inflow, outflow, inflow.subtract(outflow), transfers);
    }

    public PeriodicReport periodic(ReportPeriod period, Instant from, Instant to, String currency) {
        DateRange range = DateRange.resolve(from, to, clock);
        requireCurrency(currency);
        return new PeriodicReport(period, range.from(), range.to(), currency,
                reports.periodic(currency, period.sqlUnit(), range.from(), range.to()));
    }

    public AccountStatement accountStatement(Long accountId, Instant from, Instant to) {
        Account account = accounts.findById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ACCOUNT_NOT_FOUND,
                        "Account not found: " + accountId));
        DateRange range = DateRange.resolve(from, to, clock);
        AccountFlowTotals t = reports.accountFlow(accountId, range.from(), range.to());
        BigDecimal totalIn = t.deposits().add(t.transfersIn());
        BigDecimal totalOut = t.withdrawals().add(t.transfersOut());
        return new AccountStatement(accountId, account.getCurrency(), range.from(), range.to(),
                t.deposits(), t.withdrawals(), t.transfersIn(), t.transfersOut(),
                totalIn, totalOut, totalIn.subtract(totalOut), t.successfulCount(), t.failedCount());
    }

    public StatusStats statusStats(Instant from, Instant to) {
        DateRange range = DateRange.resolve(from, to, clock);
        Map<String, Long> counts = reports.countsByStatus(range.from(), range.to());
        long success = counts.getOrDefault(TransactionStatus.SUCCESS.name(), 0L);
        long failed = counts.getOrDefault(TransactionStatus.FAILED.name(), 0L);
        long pending = counts.getOrDefault(TransactionStatus.PENDING.name(), 0L);
        long total = success + failed + pending;
        BigDecimal rate = total == 0
                ? BigDecimal.ZERO.setScale(2)
                : BigDecimal.valueOf(success).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP);
        List<FailureReasonCount> reasons = reports.topFailureReasons(range.from(), range.to(), TOP_FAILURE_REASONS);
        return new StatusStats(range.from(), range.to(), total, success, failed, pending, rate, reasons);
    }

    private static void requireCurrency(String currency) {
        if (currency == null || !CURRENCY.matcher(currency).matches()) {
            throw new InvalidRequestException(ErrorCode.INVALID_CURRENCY, "currency must be a 3-letter upper-case code");
        }
    }

    /** Half-open range [from, to). Defaults to the last 30 days ending now. */
    private record DateRange(Instant from, Instant to) {

        static DateRange resolve(Instant from, Instant to, Clock clock) {
            Instant end = to != null ? to : Instant.now(clock);
            Instant start = from != null ? from : end.minus(DEFAULT_RANGE_DAYS, ChronoUnit.DAYS);
            if (!start.isBefore(end)) {
                throw new InvalidRequestException(ErrorCode.INVALID_DATE_RANGE, "'from' must be before 'to'");
            }
            return new DateRange(start, end);
        }
    }
}
