package com.baba.Service;

import com.baba.entity.Product;
import com.baba.entity.Warehouse;
import com.baba.exception.InsufficientStockException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The single stock rule that remains after the no-validation round:
 * a net outgoing quantity for one product in one warehouse must not
 * exceed the quantity actually available in that warehouse.
 *
 * <p>Callers express every stock effect of one request as signed legs
 * (negative = stock leaves the warehouse, positive = stock enters it),
 * including reversal legs for edits/cancellations. Legs for the same
 * warehouse/product are summed first, so duplicate lines in one request
 * are compared together and an edit is judged by its net difference
 * rather than by each leg separately. A zero or positive net leg
 * (including a negative or zero outgoing quantity, which adds stock or
 * changes nothing) is never rejected by this rule. Equality with the
 * available quantity is allowed; all arithmetic is exact BigDecimal.
 *
 * <p>This class only compares; each service locks the warehouse/stock
 * rows (in warehouse/product order) and supplies the available quantity
 * before applying any deduction, inside its transaction.
 */
final class StockGuard {

    private StockGuard() {
    }

    record Leg(Long warehouseId, String warehouseName,
               Long productId, String productName,
               BigDecimal delta) {

        static Leg of(Warehouse warehouse, Product product, BigDecimal delta) {
            return new Leg(
                    warehouse == null ? null : warehouse.getId(),
                    warehouse == null ? null : warehouse.getName(),
                    product == null ? null : product.getId(),
                    product == null ? null : product.getName(),
                    delta == null ? BigDecimal.ZERO : delta);
        }

        Leg withWarehouseName(String name) {
            return new Leg(warehouseId, name, productId, productName, delta);
        }

        Leg withProductName(String name) {
            return new Leg(warehouseId, warehouseName, productId, name, delta);
        }
    }

    /** Sums legs per warehouse/product, sorted for consistent row locking. */
    static List<Leg> aggregate(Collection<Leg> legs) {
        Map<String, Leg> byKey = new LinkedHashMap<>();
        for (Leg leg : legs) {
            if (leg == null) continue;
            String key = leg.warehouseId() + ":" + leg.productId();
            Leg existing = byKey.get(key);
            if (existing == null) {
                byKey.put(key, leg);
            } else {
                byKey.put(key, new Leg(
                        existing.warehouseId(),
                        existing.warehouseName() != null
                                ? existing.warehouseName() : leg.warehouseName(),
                        existing.productId(),
                        existing.productName() != null
                                ? existing.productName() : leg.productName(),
                        existing.delta().add(leg.delta())));
            }
        }
        List<Leg> result = new ArrayList<>(byKey.values());
        result.sort(Comparator
                .comparing(Leg::warehouseId,
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Leg::productId,
                        Comparator.nullsLast(Comparator.naturalOrder())));
        return result;
    }

    /**
     * Rejects only a net deduction larger than the available quantity.
     * {@code available} is the current stock (zero when no stock row
     * exists yet); it may itself be negative from earlier free-value
     * entries, in which case any positive outgoing quantity exceeds it.
     */
    static void requireAvailable(Leg aggregatedLeg, BigDecimal available) {
        BigDecimal delta = aggregatedLeg.delta() == null
                ? BigDecimal.ZERO : aggregatedLeg.delta();
        if (delta.signum() >= 0) return;
        BigDecimal outgoing = delta.negate();
        BigDecimal availableQuantity = available == null
                ? BigDecimal.ZERO : available;
        if (outgoing.compareTo(availableQuantity) > 0) {
            throw new InsufficientStockException(
                    aggregatedLeg.productId(),
                    aggregatedLeg.warehouseId(),
                    aggregatedLeg.productName(),
                    aggregatedLeg.warehouseName(),
                    outgoing,
                    availableQuantity);
        }
    }
}
