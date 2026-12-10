package com.example.ledger.transaction;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Up to {@value BatchTransferService#MAX_ITEMS} transfers in one request.
 *
 * @param atomic true: all-or-nothing in one database transaction; false: each item on its own
 */
public record BatchTransferRequest(
        @NotEmpty @Size(max = BatchTransferService.MAX_ITEMS) List<@Valid @NotNull TransferRequest> transfers,
        boolean atomic) {
}
