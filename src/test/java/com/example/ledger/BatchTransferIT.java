package com.example.ledger;

import com.example.ledger.account.AccountResponse;
import com.example.ledger.transaction.BatchItemRejectedException;
import com.example.ledger.transaction.BatchTransferResult;
import com.example.ledger.transaction.BatchTransferService;
import com.example.ledger.transaction.MovementCommand;
import com.example.ledger.transaction.TransactionStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
@TestPropertySource(properties = "app.security.api-key=test-key")
class BatchTransferIT extends IntegrationTestBase {

    @Autowired
    private BatchTransferService batches;
    @Autowired
    private MockMvc mockMvc;

    @Test
    void atomicBatchPaysEveryoneFromOneAccountInASingleTransaction() {
        AccountResponse payer = newFundedAccount("1000.00");
        List<AccountResponse> payees = List.of(newFundedAccount("0"), newFundedAccount("0"), newFundedAccount("0"));

        BatchTransferResult result = batches.execute(List.of(
                transfer(payer, payees.get(0), "100.00"),
                transfer(payer, payees.get(1), "200.00"),
                transfer(payer, payees.get(2), "300.00")), true, null);

        assertThat(result.succeeded()).isEqualTo(3);
        assertThat(result.items()).allSatisfy(item ->
                assertThat(item.transaction().status()).isEqualTo(TransactionStatus.SUCCESS));
        assertThat(balanceOf(payer.id())).isEqualByComparingTo("400.00");
        assertThat(balanceOf(payees.get(2).id())).isEqualByComparingTo("300.00");
    }

    @Test
    void atomicBatchIsRolledBackEntirelyWhenOneItemFails() {
        AccountResponse payer = newFundedAccount("250.00");
        AccountResponse payee = newFundedAccount("0");

        assertThatThrownBy(() -> batches.execute(List.of(
                transfer(payer, payee, "100.00"),
                transfer(payer, payee, "100.00"),
                transfer(payer, payee, "100.00")), true, null))
                .isInstanceOfSatisfying(BatchItemRejectedException.class,
                        ex -> assertThat(ex.getIndex()).as("third item overdraws").isEqualTo(2));

        assertThat(balanceOf(payer.id())).as("first two items were undone").isEqualByComparingTo("250.00");
        assertThat(balanceOf(payee.id())).isEqualByComparingTo("0");
        assertThat(rowsOf(payer.id()))
                .filteredOn(tx -> tx.getStatus() == TransactionStatus.FAILED)
                .as("the rejected attempt stays in the history").hasSize(1);
    }

    @Test
    void independentBatchReportsEachItemSeparately() {
        AccountResponse payer = newFundedAccount("250.00");
        AccountResponse payee = newFundedAccount("0");

        BatchTransferResult result = batches.execute(List.of(
                transfer(payer, payee, "100.00"),
                transfer(payer, payee, "500.00"),
                transfer(payer, payee, "100.00")), false, null);

        assertThat(result.succeeded()).isEqualTo(2);
        assertThat(result.failed()).isEqualTo(1);
        assertThat(result.items().get(1).errorCode()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(balanceOf(payee.id())).isEqualByComparingTo("200.00");
    }

    @Test
    void repeatingABatchWithTheSameKeyDoesNotMoveMoneyTwice() {
        AccountResponse payer = newFundedAccount("1000.00");
        AccountResponse payee = newFundedAccount("0");
        String key = "batch-" + UUID.randomUUID();
        List<MovementCommand> items = List.of(transfer(payer, payee, "10.00"), transfer(payer, payee, "20.00"));

        BatchTransferResult first = batches.execute(items, true, key);
        BatchTransferResult second = batches.execute(items, true, key);

        assertThat(first.replayed()).isFalse();
        assertThat(second.replayed()).isTrue();
        assertThat(second.items().get(1).transaction().referenceNo())
                .isEqualTo(first.items().get(1).transaction().referenceNo());
        assertThat(balanceOf(payee.id())).isEqualByComparingTo("30.00");
    }

    @Test
    void largeAtomicBatchKeepsMoneyConserved() {
        AccountResponse payer = newFundedAccount("10000.00");
        AccountResponse payee = newFundedAccount("0");
        List<MovementCommand> items = new ArrayList<>();
        for (int i = 0; i < BatchTransferService.MAX_ITEMS; i++) {
            items.add(transfer(payer, payee, "1.50"));
        }

        batches.execute(items, true, null);

        assertThat(balanceOf(payee.id())).isEqualByComparingTo("150.00");
        assertThat(balanceOf(payer.id())).isEqualByComparingTo(ledgerNet(payer.id()));
    }

    @Test
    void httpEndpointValidatesSizeAndReturns201ForAtomicBatches() throws Exception {
        AccountResponse payer = newFundedAccount("100.00");
        AccountResponse payee = newFundedAccount("0");
        String one = "{\"sourceAccountId\":" + payer.id() + ",\"targetAccountId\":" + payee.id() + ",\"amount\":5}";

        mockMvc.perform(post("/api/v1/transactions/transfers/batch").header("X-API-Key", "test-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"atomic\":true,\"transfers\":[" + one + "," + one + "]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.succeeded").value(2));

        mockMvc.perform(post("/api/v1/transactions/transfers/batch").header("X-API-Key", "test-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"atomic\":true,\"transfers\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    private static MovementCommand transfer(AccountResponse from, AccountResponse to, String amount) {
        return MovementCommand.transfer(from.id(), to.id(), new BigDecimal(amount), null);
    }
}
