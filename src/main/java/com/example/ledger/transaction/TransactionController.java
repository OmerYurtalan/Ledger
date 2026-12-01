package com.example.ledger.transaction;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/transactions")
@Tag(name = "Transactions")
public class TransactionController {

    private final MoneyMovementService movements;

    public TransactionController(MoneyMovementService movements) {
        this.movements = movements;
    }

    @PostMapping("/deposits")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Deposit money into an account")
    public TransactionResponse deposit(@Valid @RequestBody DepositRequest request) {
        return TransactionResponse.from(
                movements.execute(MovementCommand.deposit(request.accountId(), request.amount(), null)));
    }

    @PostMapping("/withdrawals")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Withdraw money from an account")
    public TransactionResponse withdraw(@Valid @RequestBody WithdrawRequest request) {
        return TransactionResponse.from(
                movements.execute(MovementCommand.withdraw(request.accountId(), request.amount(), null)));
    }
    @PostMapping("/transfers")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Transfer money between two accounts")
    public TransactionResponse transfer(@Valid @RequestBody TransferRequest request) {
        return TransactionResponse.from(movements.execute(MovementCommand.transfer(
                request.sourceAccountId(), request.targetAccountId(), request.amount(), null)));
    }
}