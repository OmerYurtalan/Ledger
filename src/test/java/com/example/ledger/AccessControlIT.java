package com.example.ledger;

import com.example.ledger.account.AccountResponse;
import com.example.ledger.account.OpenAccountRequest;
import com.example.ledger.customer.CustomerCredentialService;
import com.example.ledger.customer.CustomerRequest;
import com.example.ledger.customer.CustomerResponse;
import com.example.ledger.transaction.MovementCommand;
import com.example.ledger.transaction.MovementResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Customer keys see and move only their own money; the administrator key keeps full access. */
@AutoConfigureMockMvc
@TestPropertySource(properties = "app.security.api-key=test-key")
class AccessControlIT extends IntegrationTestBase {

    private static final String API_KEY = "test-key";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private CustomerCredentialService credentials;

    private record Owner(long customerId, long accountId, String apiKey) {
    }

    private Owner newOwner(String deposit) {
        CustomerResponse customer = customerService.create(
                new CustomerRequest("Owner", "owner-" + UUID.randomUUID() + "@example.com"));
        AccountResponse account = accountService.open(customer.id(), new OpenAccountRequest("TRY"));
        BigDecimal amount = new BigDecimal(deposit);
        if (amount.signum() > 0) {
            movements.execute(MovementCommand.deposit(account.id(), amount, null));
        }
        return new Owner(customer.id(), account.id(), credentials.issue(customer.id()).apiKey());
    }

    private BigDecimal balance(Long accountId) {
        return accountService.get(accountId).balance();
    }

    private MockHttpServletResponse call(MockHttpServletRequestBuilder request, String key) throws Exception {
        if (key != null) {
            request.header("X-API-Key", key);
        }
        return mockMvc.perform(request).andReturn().getResponse();
    }

    private MockHttpServletResponse get(String url, String key) throws Exception {
        return call(MockMvcRequestBuilders.get(url), key);
    }

    private MockHttpServletResponse post(String url, String json, String key) throws Exception {
        return call(MockMvcRequestBuilders.post(url).contentType(MediaType.APPLICATION_JSON).content(json), key);
    }

    @Test
    void customerReadsOwnAccountBalanceAndHistory() throws Exception {
        Owner alice = newOwner("200.00");

        assertThat(get("/api/v1/accounts/" + alice.accountId(), alice.apiKey()).getStatus()).isEqualTo(200);
        assertThat(get("/api/v1/accounts/" + alice.accountId() + "/balance", alice.apiKey()).getStatus()).isEqualTo(200);
        assertThat(get("/api/v1/accounts/" + alice.accountId() + "/transactions", alice.apiKey()).getStatus()).isEqualTo(200);
        assertThat(get("/api/v1/customers/" + alice.customerId(), alice.apiKey()).getStatus()).isEqualTo(200);
        assertThat(get("/api/v1/customers/" + alice.customerId() + "/accounts", alice.apiKey()).getStatus()).isEqualTo(200);
        assertThat(get("/api/v1/reports/accounts/" + alice.accountId(), alice.apiKey()).getStatus()).isEqualTo(200);
    }

    @Test
    void customerKeyIdentifiesItsOwner() throws Exception {
        Owner alice = newOwner("0");

        JsonNode me = objectMapper.readTree(get("/api/v1/me", alice.apiKey()).getContentAsString());

        assertThat(me.get("role").asText()).isEqualTo("CUSTOMER");
        assertThat(me.get("customerId").asLong()).isEqualTo(alice.customerId());
    }

    @Test
    void customerCannotBatchTransferFromSomeoneElsesAccount() throws Exception {
        Owner alice = newOwner("200.00");
        Owner bob = newOwner("100.00");
        String items = "[{\"sourceAccountId\":" + alice.accountId() + ",\"targetAccountId\":" + bob.accountId()
                + ",\"amount\":1},{\"sourceAccountId\":" + bob.accountId() + ",\"targetAccountId\":" + alice.accountId()
                + ",\"amount\":50}]";

        MockHttpServletResponse response = post("/api/v1/transactions/transfers/batch",
                "{\"atomic\":false,\"transfers\":" + items + "}", alice.apiKey());

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(balance(bob.accountId())).as("no item ran").isEqualByComparingTo("100.00");
        assertThat(balance(alice.accountId())).isEqualByComparingTo("200.00");
    }

    @Test
    void customerCannotReadAnotherCustomersData() throws Exception {
        Owner alice = newOwner("200.00");
        Owner bob = newOwner("100.00");

        for (String url : new String[]{
                "/api/v1/accounts/" + bob.accountId(),
                "/api/v1/accounts/" + bob.accountId() + "/balance",
                "/api/v1/accounts/" + bob.accountId() + "/transactions",
                "/api/v1/customers/" + bob.customerId(),
                "/api/v1/customers/" + bob.customerId() + "/accounts",
                "/api/v1/reports/accounts/" + bob.accountId()}) {
            MockHttpServletResponse response = get(url, alice.apiKey());
            assertThat(response.getStatus()).as(url).isEqualTo(403);
            assertThat(objectMapper.readTree(response.getContentAsString()).get("code").asText()).isEqualTo("FORBIDDEN");
        }
    }

    @Test
    void customerCannotMoveMoneyOutOfOrIntoSomeoneElsesAccount() throws Exception {
        Owner alice = newOwner("200.00");
        Owner bob = newOwner("100.00");

        assertThat(post("/api/v1/transactions/withdrawals",
                "{\"accountId\":" + bob.accountId() + ",\"amount\":10}", alice.apiKey()).getStatus()).isEqualTo(403);
        assertThat(post("/api/v1/transactions/deposits",
                "{\"accountId\":" + bob.accountId() + ",\"amount\":10}", alice.apiKey()).getStatus()).isEqualTo(403);
        assertThat(post("/api/v1/transactions/transfers",
                "{\"sourceAccountId\":" + bob.accountId() + ",\"targetAccountId\":" + alice.accountId()
                        + ",\"amount\":10}", alice.apiKey()).getStatus()).isEqualTo(403);

        assertThat(balance(bob.accountId())).isEqualByComparingTo("100.00");
        assertThat(balance(alice.accountId())).isEqualByComparingTo("200.00");
    }

    @Test
    void customerCanTransferToAnotherCustomersAccount() throws Exception {
        Owner alice = newOwner("200.00");
        Owner bob = newOwner("100.00");

        MockHttpServletResponse response = post("/api/v1/transactions/transfers",
                "{\"sourceAccountId\":" + alice.accountId() + ",\"targetAccountId\":" + bob.accountId()
                        + ",\"amount\":50}", alice.apiKey());

        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        assertThat(response.getContentAsString())
                .contains("\"initiatedBy\":\"customer:" + alice.customerId() + "\"");
        assertThat(balance(alice.accountId())).isEqualByComparingTo("150.00");
        assertThat(balance(bob.accountId())).isEqualByComparingTo("150.00");
    }

    @Test
    void transactionDetailIsVisibleOnlyToTheAccountsInvolved() throws Exception {
        Owner alice = newOwner("10.00");
        Owner bob = newOwner("0");
        Owner carol = newOwner("0");
        MovementResult result = movements.execute(
                MovementCommand.transfer(alice.accountId(), bob.accountId(), BigDecimal.ONE, null));
        String reference = result.transaction().getReferenceNo().toString();

        assertThat(get("/api/v1/transactions/" + reference, alice.apiKey()).getStatus()).isEqualTo(200);
        assertThat(get("/api/v1/transactions/" + reference, bob.apiKey()).getStatus()).isEqualTo(200);
        assertThat(get("/api/v1/transactions/" + reference, carol.apiKey()).getStatus()).isEqualTo(403);
    }

    @Test
    void customerCannotUseAdministratorOperations() throws Exception {
        Owner alice = newOwner("10.00");

        assertThat(post("/api/v1/customers", "{\"fullName\":\"X\",\"email\":\"x-" + UUID.randomUUID()
                + "@example.com\"}", alice.apiKey()).getStatus()).isEqualTo(403);
        assertThat(get("/api/v1/customers", alice.apiKey()).getStatus()).isEqualTo(403);
        assertThat(get("/api/v1/reports/summary", alice.apiKey()).getStatus()).isEqualTo(403);
        assertThat(get("/api/v1/reports/periodic", alice.apiKey()).getStatus()).isEqualTo(403);
        assertThat(get("/api/v1/reports/status-stats", alice.apiKey()).getStatus()).isEqualTo(403);
        assertThat(post("/api/v1/customers/" + alice.customerId() + "/api-key", "", alice.apiKey()).getStatus())
                .isEqualTo(403);
    }

    @Test
    void missingOrUnknownKeysAreUnauthorized() throws Exception {
        Owner alice = newOwner("10.00");
        String url = "/api/v1/accounts/" + alice.accountId();

        assertThat(get(url, null).getStatus()).isEqualTo(401);
        assertThat(get(url, "lk_not-a-real-key").getStatus()).isEqualTo(401);
        assertThat(get(url, "").getStatus()).isEqualTo(401);
    }

    @Test
    void issuingANewKeyInvalidatesTheOldOne() throws Exception {
        Owner alice = newOwner("10.00");
        String url = "/api/v1/accounts/" + alice.accountId();
        assertThat(get(url, alice.apiKey()).getStatus()).isEqualTo(200);

        MockHttpServletResponse rotated = post("/api/v1/customers/" + alice.customerId() + "/api-key", "", API_KEY);
        assertThat(rotated.getStatus()).isEqualTo(201);
        JsonNode body = objectMapper.readTree(rotated.getContentAsString());
        String newKey = body.get("apiKey").asText();

        assertThat(newKey).startsWith("lk_");
        assertThat(get(url, alice.apiKey()).getStatus()).isEqualTo(401);
        assertThat(get(url, newKey).getStatus()).isEqualTo(200);
    }

    @Test
    void administratorKeyHasFullAccess() throws Exception {
        Owner alice = newOwner("10.00");

        assertThat(get("/api/v1/accounts/" + alice.accountId(), API_KEY).getStatus()).isEqualTo(200);
        assertThat(get("/api/v1/customers", API_KEY).getStatus()).isEqualTo(200);
        assertThat(get("/api/v1/reports/summary", API_KEY).getStatus()).isEqualTo(200);
        assertThat(post("/api/v1/transactions/deposits",
                "{\"accountId\":" + alice.accountId() + ",\"amount\":5}", API_KEY).getStatus()).isEqualTo(201);
    }
}
