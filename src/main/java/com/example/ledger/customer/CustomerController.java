package com.example.ledger.customer;

import com.example.ledger.common.ErrorCode;
import com.example.ledger.common.InvalidRequestException;
import com.example.ledger.common.PageResponse;
import com.example.ledger.security.AccessControl;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;

@RestController
@RequestMapping("/api/v1/customers")
@Tag(name = "Customers")
public class CustomerController {

    private static final Set<String> SORTABLE = Set.of("id", "fullName", "email", "createdAt", "updatedAt");

    private final CustomerService customerService;
    private final CustomerCredentialService credentials;
    private final AccessControl access;

    public CustomerController(CustomerService customerService, CustomerCredentialService credentials,
                              AccessControl access) {
        this.customerService = customerService;
        this.credentials = credentials;
        this.access = access;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a customer (administrator only)")
    public CustomerResponse create(@Valid @RequestBody CustomerRequest request) {
        access.requireAdmin();
        return customerService.create(request);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update a customer")
    public CustomerResponse update(@PathVariable Long id, @Valid @RequestBody CustomerRequest request) {
        access.requireCustomer(id);
        return customerService.update(id, request);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a customer")
    public CustomerResponse get(@PathVariable Long id) {
        access.requireCustomer(id);
        return customerService.get(id);
    }

    @GetMapping
    @Operation(summary = "List customers (administrator only; paged; sort=id,asc | fullName,desc ...)")
    public PageResponse<CustomerResponse> list(@PageableDefault(size = 20, sort = "id") Pageable pageable) {
        access.requireAdmin();
        for (Sort.Order order : pageable.getSort()) {
            if (!SORTABLE.contains(order.getProperty())) {
                throw new InvalidRequestException(ErrorCode.VALIDATION_ERROR,
                        "Cannot sort by '" + order.getProperty() + "'. Allowed: " + SORTABLE);
            }
        }
        return PageResponse.from(customerService.list(pageable));
    }

    @PostMapping("/{id}/api-key")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Issue or rotate the customer's API key (administrator only). The key is shown only once.")
    public IssuedApiKey issueApiKey(@PathVariable Long id) {
        access.requireAdmin();
        return credentials.issue(id);
    }
}
