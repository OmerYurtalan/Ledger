package com.example.ledger.customer;

import com.example.ledger.common.ConflictException;
import com.example.ledger.common.ErrorCode;
import com.example.ledger.common.ResourceNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerServiceTest {

    @Mock
    private CustomerRepository customers;

    private CustomerService service;

    @BeforeEach
    void setUp() {
        service = new CustomerService(customers);
    }

    @Test
    void createNormalizesEmailAndTrimsName() {
        when(customers.existsByEmail("ali@example.com")).thenReturn(false);
        when(customers.saveAndFlush(any(Customer.class))).thenAnswer(inv -> inv.getArgument(0));

        CustomerResponse response = service.create(new CustomerRequest("  Ali Veli ", " ALI@Example.com "));

        ArgumentCaptor<Customer> saved = ArgumentCaptor.forClass(Customer.class);
        verify(customers).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getEmail()).isEqualTo("ali@example.com");
        assertThat(response.fullName()).isEqualTo("Ali Veli");
    }

    @Test
    void createRejectsDuplicateEmail() {
        when(customers.existsByEmail("ali@example.com")).thenReturn(true);

        assertThatThrownBy(() -> service.create(new CustomerRequest("Ali Veli", "ali@example.com")))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.EMAIL_ALREADY_EXISTS));
        verify(customers, never()).saveAndFlush(any());
    }

    @Test
    void updateOfUnknownCustomerIsNotFound() {
        when(customers.findById(42L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(42L, new CustomerRequest("Ali Veli", "ali@example.com")))
                .isInstanceOfSatisfying(ResourceNotFoundException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.CUSTOMER_NOT_FOUND));
    }

    @Test
    void updateRejectsEmailOwnedByAnotherCustomer() {
        when(customers.findById(1L)).thenReturn(Optional.of(new Customer("Ali Veli", "ali@example.com")));
        when(customers.existsByEmailAndIdNot("taken@example.com", 1L)).thenReturn(true);

        assertThatThrownBy(() -> service.update(1L, new CustomerRequest("Ali Veli", "taken@example.com")))
                .isInstanceOf(ConflictException.class);
    }
}
