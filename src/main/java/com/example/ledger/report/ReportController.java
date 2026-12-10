package com.example.ledger.report;

import com.example.ledger.report.ReportDtos.AccountStatement;
import com.example.ledger.report.ReportDtos.FlowSummary;
import com.example.ledger.report.ReportDtos.PeriodicReport;
import com.example.ledger.report.ReportDtos.StatusStats;
import com.example.ledger.security.AccessControl;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/** All ranges are [from, to) in ISO-8601 instants; default is the last 30 days. */
@RestController
@RequestMapping("/api/v1/reports")
@Tag(name = "Reports")
public class ReportController {

    private final ReportService reportService;
    private final AccessControl access;

    public ReportController(ReportService reportService, AccessControl access) {
        this.reportService = reportService;
        this.access = access;
    }

    @GetMapping("/summary")
    @Operation(summary = "Total money in (deposits) and out (withdrawals) for a currency; transfers reported as volume (administrator only)")
    public FlowSummary summary(@RequestParam(required = false) Instant from,
                               @RequestParam(required = false) Instant to,
                               @RequestParam(defaultValue = "TRY") String currency) {
        access.requireAdmin();
        return reportService.summary(from, to, currency);
    }

    @GetMapping("/periodic")
    @Operation(summary = "Daily, weekly (Monday-based) or monthly transaction report (administrator only)")
    public PeriodicReport periodic(@RequestParam(defaultValue = "DAILY") ReportPeriod period,
                                   @RequestParam(required = false) Instant from,
                                   @RequestParam(required = false) Instant to,
                                   @RequestParam(defaultValue = "TRY") String currency) {
        access.requireAdmin();
        return reportService.periodic(period, from, to, currency);
    }

    @GetMapping("/accounts/{accountId}")
    @Operation(summary = "Financial movement report of one account")
    public AccountStatement accountStatement(@PathVariable Long accountId,
                                             @RequestParam(required = false) Instant from,
                                             @RequestParam(required = false) Instant to) {
        access.requireAccountOwner(accountId);
        return reportService.accountStatement(accountId, from, to);
    }

    @GetMapping("/status-stats")
    @Operation(summary = "Successful vs failed transaction statistics with top failure reasons (administrator only)")
    public StatusStats statusStats(@RequestParam(required = false) Instant from,
                                   @RequestParam(required = false) Instant to) {
        access.requireAdmin();
        return reportService.statusStats(from, to);
    }
}
