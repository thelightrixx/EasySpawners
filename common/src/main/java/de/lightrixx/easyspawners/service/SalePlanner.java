package de.lightrixx.easyspawners.service;

import de.lightrixx.easyspawners.model.Sale;
import de.lightrixx.easyspawners.model.SpawnerState;
import de.lightrixx.easyspawners.model.SpawnerType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.UUID;

public final class SalePlanner {
    private SalePlanner() {}

    public record Quote(BigDecimal total, BigDecimal ownerAmount, BigDecimal commission) {}

    public static Quote quote(
            SpawnerState state, SpawnerType type, UUID actor, int managerPercent, int decimals) {
        if (state.owner() == null
                || !state.canManage(actor)
                || state.stock().isEmpty()
                || managerPercent < 0
                || managerPercent > 100
                || decimals < 0
                || decimals > 8) {
            throw new IllegalArgumentException("Ungültiger Verkaufsauftrag.");
        }
        BigDecimal total = type.value(state.stock()).setScale(decimals, RoundingMode.DOWN);
        if (total.signum() <= 0 || total.compareTo(BigDecimal.TEN.pow(22)) >= 0)
            throw new IllegalArgumentException("Verkaufsbetrag außerhalb des Wertebereichs.");
        BigDecimal commission =
                actor.equals(state.owner())
                        ? BigDecimal.ZERO.setScale(decimals)
                        : total.multiply(BigDecimal.valueOf(managerPercent))
                                .movePointLeft(2)
                                .setScale(decimals, RoundingMode.DOWN);
        return new Quote(total, total.subtract(commission), commission);
    }

    public static Sale plan(
            SpawnerState state,
            SpawnerType type,
            UUID actor,
            String name,
            int managerPercent,
            int decimals) {
        var quote = quote(state, type, actor, managerPercent, decimals);
        var payments = new ArrayList<Sale.Payment>();
        BigDecimal ownerAmount = quote.ownerAmount();
        BigDecimal commission = quote.commission();
        if (ownerAmount.signum() > 0)
            payments.add(
                    new Sale.Payment(
                            UUID.randomUUID(),
                            state.owner(),
                            state.ownerName(),
                            ownerAmount,
                            false));
        if (commission.signum() > 0)
            payments.add(new Sale.Payment(UUID.randomUUID(), actor, name, commission, false));
        return new Sale(
                UUID.randomUUID(),
                state.id(),
                actor,
                quote.total(),
                state.stock(),
                payments,
                "PENDING",
                System.currentTimeMillis());
    }
}
