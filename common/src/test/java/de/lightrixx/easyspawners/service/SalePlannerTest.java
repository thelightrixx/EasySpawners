package de.lightrixx.easyspawners.service;

import static org.junit.jupiter.api.Assertions.*;

import de.lightrixx.easyspawners.Fixtures;
import de.lightrixx.easyspawners.model.SpawnerType;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

class SalePlannerTest {
    @Test
    void quoteMatchesPaymentsIncludingRoundingAndZeroShares() {
        var state = Fixtures.state(1, 3);
        for (var actor : List.of(Fixtures.OWNER, Fixtures.MANAGER)) {
            for (int percent : List.of(0, 33, 100)) {
                var quote = SalePlanner.quote(state, Fixtures.zombie(), actor, percent, 2);
                var sale = SalePlanner.plan(state, Fixtures.zombie(), actor, "Actor", percent, 2);
                assertEquals(new BigDecimal("0.45"), quote.total());
                assertEquals(sale.total(), quote.total());
                for (var recipient : List.of(Fixtures.OWNER, Fixtures.MANAGER)) {
                    var paid =
                            sale.payments().stream()
                                    .filter(payment -> recipient.equals(payment.recipient()))
                                    .map(payment -> payment.amount())
                                    .findFirst()
                                    .orElse(new BigDecimal("0.00"));
                    assertEquals(
                            paid,
                            recipient.equals(Fixtures.OWNER)
                                    ? quote.ownerAmount()
                                    : quote.commission());
                }
            }
        }
    }

    @Test
    void ownerGetsEntireProceeds() {
        var sale =
                SalePlanner.plan(
                        Fixtures.state(1, 60), Fixtures.zombie(), Fixtures.OWNER, "Owner", 40, 2);
        assertEquals(new BigDecimal("9.00"), sale.total());
        assertEquals(1, sale.payments().size());
        assertEquals(Fixtures.OWNER, sale.payments().getFirst().recipient());
        assertEquals(sale.total(), sale.payments().getFirst().amount());
    }

    @Test
    void managerGetsFortyPercentAndOwnerGetsSixtyPercent() {
        var sale =
                SalePlanner.plan(
                        Fixtures.state(64, 3840),
                        Fixtures.zombie(),
                        Fixtures.MANAGER,
                        "Manager",
                        40,
                        2);
        assertEquals(new BigDecimal("576.00"), sale.total());
        assertEquals(new BigDecimal("345.60"), sale.payments().get(0).amount());
        assertEquals(new BigDecimal("230.40"), sale.payments().get(1).amount());
        assertEquals(Fixtures.OWNER, sale.payments().get(0).recipient());
        assertNotEquals(
                sale.payments().get(0).transactionId(), sale.payments().get(1).transactionId());
    }

    @Test
    void roundingRemainderGoesToOwnerAndNoMoneyIsCreated() {
        var type =
                new SpawnerType(
                        "zombie",
                        "ZOMBIE",
                        "Zombie",
                        BigDecimal.ONE,
                        List.of(new SpawnerType.Loot("ROTTEN_FLESH", new BigDecimal("0.01"), 1)));
        var sale = SalePlanner.plan(Fixtures.state(1, 3), type, Fixtures.MANAGER, "Manager", 40, 2);
        assertEquals(new BigDecimal("0.02"), sale.payments().get(0).amount());
        assertEquals(new BigDecimal("0.01"), sale.payments().get(1).amount());
        assertEquals(
                sale.total(),
                sale.payments().stream()
                        .map(p -> p.amount())
                        .reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    @Test
    void zeroShareNeverCreatesZeroValueApiRequest() {
        var sale =
                SalePlanner.plan(
                        Fixtures.state(1, 1), Fixtures.zombie(), Fixtures.MANAGER, "Manager", 0, 2);
        assertEquals(1, sale.payments().size());
        assertTrue(sale.payments().stream().allMatch(p -> p.amount().signum() > 0));
    }

    @Test
    void unknownPlayerEmptyStockAndMissingPriceCannotBeSold() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        SalePlanner.plan(
                                Fixtures.state(1, 1),
                                Fixtures.zombie(),
                                UUID.randomUUID(),
                                "Other",
                                40,
                                2));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        SalePlanner.plan(
                                Fixtures.state(1, 0),
                                Fixtures.zombie(),
                                Fixtures.OWNER,
                                "Owner",
                                40,
                                2));
        assertThrows(
                IllegalArgumentException.class,
                () -> Fixtures.zombie().value(java.util.Map.of("BONE", 4L)));
    }
}
