package com.example.ledger.customer;

import com.example.ledger.common.ConflictException;
import com.example.ledger.common.ErrorCode;
import com.example.ledger.common.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Service
public class CustomerService {

    private final CustomerRepository customers;

    public CustomerService(CustomerRepository customers) {
        this.customers = customers;
    }

    @Transactional
    public CustomerResponse create(CustomerRequest request) {
        String email = normalize(request.email());
        if (customers.existsByEmail(email)) {
            throw emailTaken(email);
        }
        Customer saved = customers.saveAndFlush(new Customer(request.fullName().trim(), email));
        return CustomerResponse.from(saved);
    }

    @Transactional
    public CustomerResponse update(Long id, CustomerRequest request) {
        Customer customer = find(id);
        String email = normalize(request.email());
        if (customers.existsByEmailAndIdNot(email, id)) {
            throw emailTaken(email);
        }
        customer.update(request.fullName().trim(), email);
        return CustomerResponse.from(customers.saveAndFlush(customer));
    }

    @Transactional(readOnly = true)
    public CustomerResponse get(Long id) {
        return CustomerResponse.from(find(id));
    }

    @Transactional(readOnly = true)
    public Page<CustomerResponse> list(Pageable pageable) {
        return customers.findAll(pageable).map(CustomerResponse::from);
    }

    private Customer find(Long id) {
        return customers.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.CUSTOMER_NOT_FOUND,
                        "Customer not found: " + id));
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static ConflictException emailTaken(String email) {
        return new ConflictException(ErrorCode.EMAIL_ALREADY_EXISTS,
                "A customer with email " + email + " already exists");
    }
}
