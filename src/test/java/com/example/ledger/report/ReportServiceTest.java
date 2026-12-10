package com.example.ledger.report;

import com.example.ledger.account.AccountRepository;
import com.example.ledger.common.ErrorCode;
import com.example.ledger.common.InvalidRequestException;
import com.example.ledger.report.ReportDtos.StatusStats;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReportServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");

    @Mock
    private ReportRepository repository;
    @Mock
    private AccountRepository accounts;

    private ReportService service;

    @BeforeEach
    void setUp() {
        service = new ReportService(repository, accounts, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void missingRangeDefaultsToTheLast30Days() {
        Instant expectedFrom = NOW.minus(30, ChronoUnit.DAYS);
        when(repository.successfulTotalsByType("TRY", expectedFrom, NOW)).thenReturn(Map.of());

        var summary = service.summary(null, null, "TRY");

        assertThat(summary.from()).isEqualTo(expectedFrom);
        assertThat(summary.to()).isEqualTo(NOW);
        assertThat(summary.totalInflow()).isEqualByComparingTo("0");
    }

    @Test
    void reversedRangeIsRejected() {
        assertThatThrownBy(() -> service.summary(NOW, NOW.minusSeconds(1), "TRY"))
                .isInstanceOfSatisfying(InvalidRequestException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.INVALID_DATE_RANGE));
    }

    @Test
    void currencyMustBeAThreeLetterUpperCaseCode() {
        assertThatThrownBy(() -> service.periodic(ReportPeriod.DAILY, null, null, "try; drop table"))
                .isInstanceOfSatisfying(InvalidRequestException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.INVALID_CURRENCY));
    }

    @Test
    void successRateIsAPercentageRoundedToTwoDecimals() {
        when(repository.countsByStatus(NOW.minus(30, ChronoUnit.DAYS), NOW))
                .thenReturn(Map.of("SUCCESS", 2L, "FAILED", 1L));
        when(repository.topFailureReasons(any(), any(), anyInt()))
                .thenReturn(List.of());

        StatusStats stats = service.statusStats(null, null);

        assertThat(stats.total()).isEqualTo(3);
        assertThat(stats.successRatePercent()).isEqualByComparingTo(new BigDecimal("66.67"));
        verify(repository).topFailureReasons(NOW.minus(30, ChronoUnit.DAYS), NOW, 10);
    }
}
