package com.example.ledger.transaction;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/transactions")
@Tag(name = "Transactions")
public class TransactionController {

    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";
    private static final String IDEMPOTENCY_DOC =
            "Client-generated unique key (max 64 chars). Repeating a request with the same key returns "
                    + "the original result instead of executing it again.";

    private final MoneyMovementService movements;

    public TransactionController(MoneyMovementService movements) {
        this.movements = movements;
    }

    @PostMapping("/deposits")
    @Operation(summary = "Deposit money into an account")
    public ResponseEntity<TransactionResponse> deposit(
            @Parameter(description = IDEMPOTENCY_DOC) @RequestHeader(value = IDEMPOTENCY_HEADER, required = false) String key,
            @Valid @RequestBody DepositRequest request) {
        return respond(movements.execute(MovementCommand.deposit(request.accountId(), request.amount(), key)));
    }

    @PostMapping("/withdrawals")
    @Operation(summary = "Withdraw money from an account")
    public ResponseEntity<TransactionResponse> withdraw(
            @Parameter(description = IDEMPOTENCY_DOC) @RequestHeader(value = IDEMPOTENCY_HEADER, required = false) String key,
            @Valid @RequestBody WithdrawRequest request) {
        return respond(movements.execute(MovementCommand.withdraw(request.accountId(), request.amount(), key)));
    }

    @PostMapping("/transfers")
    @Operation(summary = "Transfer money between two accounts")
    public ResponseEntity<TransactionResponse> transfer(
            @Parameter(description = IDEMPOTENCY_DOC) @RequestHeader(value = IDEMPOTENCY_HEADER, required = false) String key,
            @Valid @RequestBody TransferRequest request) {
        return respond(movements.execute(MovementCommand.transfer(
                request.sourceAccountId(), request.targetAccountId(), request.amount(), key)));
    }

    private ResponseEntity<TransactionResponse> respond(MovementResult result) {
        HttpStatus status = result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(TransactionResponse.from(result.transaction()));
    }
}