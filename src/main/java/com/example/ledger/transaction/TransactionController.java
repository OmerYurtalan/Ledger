package com.example.ledger.transaction;

import com.example.ledger.common.PageResponse;
import com.example.ledger.security.AccessControl;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Transactions")
public class TransactionController {

    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";
    private static final String IDEMPOTENCY_DOC =
            "Client-generated unique key (max 64 chars). Repeating a request with the same key returns "
                    + "the original result instead of executing it again.";

    private final MoneyMovementService movements;
    private final BatchTransferService batches;
    private final TransactionQueryService queries;
    private final AccessControl access;

    public TransactionController(MoneyMovementService movements, BatchTransferService batches,
                                 TransactionQueryService queries, AccessControl access) {
        this.movements = movements;
        this.batches = batches;
        this.queries = queries;
        this.access = access;
    }

    @PostMapping("/transactions/deposits")
    @Operation(summary = "Deposit money into an account")
    public ResponseEntity<TransactionResponse> deposit(
            @Parameter(description = IDEMPOTENCY_DOC) @RequestHeader(value = IDEMPOTENCY_HEADER, required = false) String key,
            @Valid @RequestBody DepositRequest request) {
        access.requireAccountOwner(request.accountId());
        return respond(movements.execute(MovementCommand.deposit(request.accountId(), request.amount(), key)
                .initiatedBy(caller())));
    }

    @PostMapping("/transactions/withdrawals")
    @Operation(summary = "Withdraw money from an account")
    public ResponseEntity<TransactionResponse> withdraw(
            @Parameter(description = IDEMPOTENCY_DOC) @RequestHeader(value = IDEMPOTENCY_HEADER, required = false) String key,
            @Valid @RequestBody WithdrawRequest request) {
        access.requireAccountOwner(request.accountId());
        return respond(movements.execute(MovementCommand.withdraw(request.accountId(), request.amount(), key)
                .initiatedBy(caller())));
    }

    @PostMapping("/transactions/transfers")
    @Operation(summary = "Transfer money between two accounts")
    public ResponseEntity<TransactionResponse> transfer(
            @Parameter(description = IDEMPOTENCY_DOC) @RequestHeader(value = IDEMPOTENCY_HEADER, required = false) String key,
            @Valid @RequestBody TransferRequest request) {
        // Only the source account must be yours; you may send money to anyone's account.
        access.requireAccountOwner(request.sourceAccountId());
        return respond(movements.execute(MovementCommand.transfer(
                request.sourceAccountId(), request.targetAccountId(), request.amount(), key)
                .initiatedBy(caller())));
    }

    @PostMapping("/transactions/transfers/batch")
    @Operation(summary = "Up to 100 transfers in one request",
            description = "atomic=true: all-or-nothing in a single database transaction (201, or an error naming "
                    + "the failing item). atomic=false: every item runs on its own and the 200 response reports "
                    + "each item's outcome. With an Idempotency-Key, item i is stored under '<key>:<i>'.")
    public ResponseEntity<BatchTransferResult> transferBatch(
            @Parameter(description = IDEMPOTENCY_DOC) @RequestHeader(value = IDEMPOTENCY_HEADER, required = false) String key,
            @Valid @RequestBody BatchTransferRequest request) {
        List<MovementCommand> commands = request.transfers().stream()
                .map(t -> MovementCommand.transfer(t.sourceAccountId(), t.targetAccountId(), t.amount(), null)
                        .initiatedBy(caller()))
                .toList();
        access.requireOwnerOfAll(commands.stream().map(MovementCommand::sourceAccountId).toList());
        BatchTransferResult result = batches.execute(commands, request.atomic(), key);
        boolean created = request.atomic() && !result.replayed();
        return ResponseEntity.status(created ? HttpStatus.CREATED : HttpStatus.OK).body(result);
    }

    @GetMapping("/transactions/{referenceNo}")
    @Operation(summary = "Transaction details by reference number")
    public TransactionResponse get(@PathVariable UUID referenceNo) {
        TransactionResponse transaction = queries.getByReference(referenceNo);
        access.requireOwnerOfAny(transaction.sourceAccountId(), transaction.targetAccountId());
        return transaction;
    }

    @GetMapping("/accounts/{accountId}/transactions")
    @Operation(summary = "Account transaction history with filters, sorting and pagination",
            description = "'from' is inclusive and 'to' is exclusive (ISO-8601 instants, e.g. 2026-11-01T00:00:00Z).")
    public PageResponse<TransactionResponse> history(
            @PathVariable Long accountId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) TransactionType type,
            @RequestParam(required = false) TransactionStatus status,
            @RequestParam(required = false) BigDecimal minAmount,
            @RequestParam(required = false) BigDecimal maxAmount,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "CREATED_AT") TransactionSortField sortBy,
            @RequestParam(defaultValue = "DESC") Sort.Direction direction) {
        access.requireAccountOwner(accountId);
        TransactionHistoryQuery query = new TransactionHistoryQuery(accountId, from, to, type, status,
                minAmount, maxAmount, page, size, sortBy, direction);
        return PageResponse.from(queries.history(query));
    }

    private ResponseEntity<TransactionResponse> respond(MovementResult result) {
        TransactionResponse body = TransactionResponse.from(result.transaction());
        if (result.replayed()) {
            return ResponseEntity.ok().header("Idempotent-Replayed", "true").body(body);
        }
        return ResponseEntity.created(URI.create("/api/v1/transactions/" + body.referenceNo())).body(body);
    }

    private String caller() {
        return access.current().describe();
    }
}
