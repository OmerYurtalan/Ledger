package com.example.ledger.transaction;

import com.example.ledger.common.ApiErrorWriter;
import com.example.ledger.common.BusinessRuleException;
import com.example.ledger.common.ErrorCode;
import com.example.ledger.common.ForbiddenException;
import com.example.ledger.customer.CustomerRepository;
import com.example.ledger.security.AccessControl;
import com.example.ledger.security.AuthPrincipal;
import com.example.ledger.security.RateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Web layer only (no database): request validation, HTTP status codes and the error format.
 * Authentication filters are covered by the integration tests, ownership checks are mocked here.
 */
@WebMvcTest(TransactionController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(ApiErrorWriter.class)
class TransactionControllerTest {

    private static final MovementCommand DEPOSIT =
            MovementCommand.deposit(1L, new BigDecimal("10.00"), "k-1").initiatedBy("customer:7");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MoneyMovementService movements;
    @MockitoBean
    private BatchTransferService batches;
    @MockitoBean
    private TransactionQueryService queries;
    @MockitoBean
    private AccessControl access;
    @MockitoBean
    private CustomerRepository customers;
    @MockitoBean
    private RateLimiter rateLimiter;

    @BeforeEach
    void callerIsACustomer() {
        when(access.current()).thenReturn(AuthPrincipal.asCustomer(7L));
    }

    @Test
    void newDepositIs201WithLocation() throws Exception {
        FinancialTransaction tx = FinancialTransaction.success(DEPOSIT, "TRY", null, new BigDecimal("10.00"));
        when(movements.execute(DEPOSIT)).thenReturn(new MovementResult(tx, false));

        mockMvc.perform(deposit("{\"accountId\":1,\"amount\":10.00}").header("Idempotency-Key", "k-1"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/transactions/" + tx.getReferenceNo()))
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.initiatedBy").value("customer:7"));
    }

    @Test
    void replayedDepositIs200AndSaysSo() throws Exception {
        FinancialTransaction tx = FinancialTransaction.success(DEPOSIT, "TRY", null, new BigDecimal("10.00"));
        when(movements.execute(DEPOSIT)).thenReturn(new MovementResult(tx, true));

        mockMvc.perform(deposit("{\"accountId\":1,\"amount\":10.00}").header("Idempotency-Key", "k-1"))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"));
    }

    @Test
    void invalidAmountIs400WithFieldViolations() throws Exception {
        mockMvc.perform(deposit("{\"accountId\":1,\"amount\":0.001}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.violations[0].field").value("amount"));
        verifyNoInteractions(movements);
    }

    @Test
    void unknownJsonFieldsAreRejectedInsteadOfSilentlyIgnored() throws Exception {
        mockMvc.perform(deposit("{\"accountId\":1,\"amount\":10,\"currency\":\"USD\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void businessRuleViolationIs422WithItsCode() throws Exception {
        when(movements.execute(any())).thenThrow(
                new BusinessRuleException(ErrorCode.INSUFFICIENT_FUNDS, "Insufficient funds in account 1"));

        mockMvc.perform(post("/api/v1/transactions/withdrawals").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":1,\"amount\":10.00}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"))
                .andExpect(jsonPath("$.path").value("/api/v1/transactions/withdrawals"));
    }

    @Test
    void someoneElsesAccountIs403AndNothingMoves() throws Exception {
        doThrow(new ForbiddenException("Account 1 does not belong to you")).when(access).requireAccountOwner(1L);

        mockMvc.perform(deposit("{\"accountId\":1,\"amount\":10.00}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(movements);
    }

    @Test
    void badQueryParameterTypeIs400() throws Exception {
        mockMvc.perform(get("/api/v1/accounts/1/transactions").param("type", "REFUND"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void reversedAmountRangeIs400() throws Exception {
        mockMvc.perform(get("/api/v1/accounts/1/transactions").param("minAmount", "50").param("maxAmount", "10"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_AMOUNT_RANGE"));
    }

    private static MockHttpServletRequestBuilder deposit(String json) {
        return post("/api/v1/transactions/deposits").contentType(MediaType.APPLICATION_JSON).content(json);
    }
}
