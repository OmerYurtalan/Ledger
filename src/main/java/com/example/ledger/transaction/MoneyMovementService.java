package com.example.ledger.transaction;

import com.example.ledger.common.ErrorCode;
import com.example.ledger.common.InvalidRequestException;
import org.springframework.stereotype.Service;

@Service
public class MoneyMovementService {

    private final PostingService posting;

    public MoneyMovementService(PostingService posting) {
        this.posting = posting;
    }

    public FinancialTransaction execute(MovementCommand command) {
        validate(command);
        return posting.post(command);
    }

    private void validate(MovementCommand command) {
        if (command.type() == TransactionType.TRANSFER
                && command.sourceAccountId().equals(command.targetAccountId())) {
            throw new InvalidRequestException(ErrorCode.SAME_ACCOUNT_TRANSFER,
                    "Source and target accounts must be different");
        }
    }
}