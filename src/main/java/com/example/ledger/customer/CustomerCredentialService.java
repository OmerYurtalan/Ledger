package com.example.ledger.customer;

import com.example.ledger.common.ErrorCode;
import com.example.ledger.common.ResourceNotFoundException;
import com.example.ledger.security.ApiKeys;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Issues (or rotates) a customer's API key. Only the hash is persisted, so a lost key cannot be recovered. */
@Service
public class CustomerCredentialService {

    private final CustomerRepository customers;

    public CustomerCredentialService(CustomerRepository customers) {
        this.customers = customers;
    }

    @Transactional
    public IssuedApiKey issue(Long customerId) {
        Customer customer = customers.findById(customerId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.CUSTOMER_NOT_FOUND,
                        "Customer not found: " + customerId));
        String key = ApiKeys.generate();
        customer.assignApiKeyHash(ApiKeys.hash(key));
        customers.saveAndFlush(customer);
        return new IssuedApiKey(customerId, key);
    }
}
