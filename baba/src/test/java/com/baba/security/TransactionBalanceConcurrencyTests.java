package com.baba.security;

import com.baba.Service.CustomerService;
import com.baba.Service.TransactionService;
import com.baba.dto.CustomerDTO;
import com.baba.dto.TransactionDTO;
import com.baba.enums.CustomerCategory;
import com.baba.enums.PaymentMethod;
import com.baba.enums.TransactionType;
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.CustomerRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class TransactionBalanceConcurrencyTests {
    @Autowired CustomerService customers;
    @Autowired CustomerRepository customerRepository;
    @Autowired TransactionService transactions;

    @Test
    void concurrentCreationTransferAndDeletionPreserveBothCustomerBalances() throws Exception {
        Long first = customer("Concurrent first");
        Long second = customer("Concurrent second");
        List<Callable<Long>> creates = new ArrayList<>();
        for (int i = 0; i < 4; i++)
            creates.add(() -> transactions.createCustomerTransaction(first, payment("1", first), null).getId());
        List<Long> firstTransactions = parallel(creates);
        Long secondTransaction = transactions.createCustomerTransaction(second, payment("2", second), null).getId();
        amount(first, "4");
        amount(second, "2");

        parallel(List.of(
                () -> transactions.updateElectronicTransaction(firstTransactions.getFirst(),
                        payment("1", second), null).getId(),
                () -> transactions.updateElectronicTransaction(secondTransaction,
                        payment("2", first), null).getId()));
        amount(first, "5");
        amount(second, "1");

        List<Callable<Boolean>> deletes = new ArrayList<>();
        for (Long id : firstTransactions) deletes.add(() -> {
            transactions.deleteElectronicTransaction(id);
            return true;
        });
        deletes.add(() -> {
            transactions.deleteElectronicTransaction(secondTransaction);
            return true;
        });
        assertEquals(5, parallel(deletes).size());
        amount(first, "0");
        amount(second, "0");

        Long sameId = transactions.createCustomerTransaction(first, payment("3", first), null).getId();
        List<Boolean> duplicateDeletes = parallel(List.of(
                () -> deleteIfPresent(sameId),
                () -> deleteIfPresent(sameId)));
        assertEquals(1, duplicateDeletes.stream().filter(Boolean::booleanValue).count());
        amount(first, "0");
    }

    private boolean deleteIfPresent(Long id) {
        try {
            transactions.deleteElectronicTransaction(id);
            return true;
        } catch (ResourceNotFoundException ignored) {
            return false;
        }
    }

    private Long customer(String name) {
        CustomerDTO dto = new CustomerDTO();
        dto.setName(name + " " + System.nanoTime());
        dto.setCategory(CustomerCategory.MEDIUM_WHOLESALE);
        return customers.create(dto).getId();
    }

    private TransactionDTO payment(String amount, Long customerId) {
        TransactionDTO dto = new TransactionDTO();
        dto.setCustomerId(customerId);
        dto.setType(TransactionType.EXPENSE);
        dto.setPaymentMethod(PaymentMethod.CASH);
        dto.setAmount(new BigDecimal(amount));
        return dto;
    }

    private void amount(Long customerId, String expected) {
        assertEquals(0, customerRepository.findById(customerId).orElseThrow().getBalance()
                .compareTo(new BigDecimal(expected)));
    }

    private <T> List<T> parallel(List<Callable<T>> tasks) throws Exception {
        var pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) futures.add(pool.submit(() -> {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Tasks did not start");
                return task.call();
            }));
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) results.add(future.get(20, TimeUnit.SECONDS));
            return results;
        } finally {
            start.countDown();
            pool.shutdownNow();
        }
    }
}
