package com.example.ledger.account;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface AccountRepository extends JpaRepository<Account, Long> {

    List<Account> findByCustomerIdOrderById(Long customerId);

    boolean existsByAccountNumber(String accountNumber);

    /**
     * SELECT ... ORDER BY id FOR UPDATE. Always locking rows in ascending id order is what
     * prevents deadlocks between opposite transfers (A to B and B to A at the same time).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Account a where a.id in :ids order by a.id")
    List<Account> lockAllByIdIn(@Param("ids") Collection<Long> ids);
}
