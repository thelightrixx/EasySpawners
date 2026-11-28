package de.lightrixx.easyspawners.model;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record Sale(
        UUID id,
        UUID spawnerId,
        UUID actor,
        BigDecimal total,
        Map<String, Long> reserved,
        List<Payment> payments,
        String status,
        long created) {
    public Sale {
        reserved = Map.copyOf(reserved);
        payments = List.copyOf(payments);
    }

    public record Payment(
            UUID transactionId, UUID recipient, String name, BigDecimal amount, boolean paid) {}

    public boolean allPaid() {
        return payments.stream().allMatch(Payment::paid);
    }

    public boolean anyPaid() {
        return payments.stream().anyMatch(Payment::paid);
    }
}
