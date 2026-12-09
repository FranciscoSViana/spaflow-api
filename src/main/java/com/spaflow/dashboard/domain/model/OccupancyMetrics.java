package com.spaflow.dashboard.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;

public record OccupancyMetrics(

        long grossCapacityMillis,

        long blockedMillis,

        long reservedMillis,

        long completedMillis

) {

    public OccupancyMetrics {

        if (grossCapacityMillis < 0
                || blockedMillis < 0
                || reservedMillis < 0
                || completedMillis < 0) {

            throw new IllegalArgumentException(
                    "Indicadores de ocupação negativos."
            );
        }

        if (blockedMillis > grossCapacityMillis) {

            throw new IllegalArgumentException(
                    "Bloqueios superiores à capacidade."
            );
        }

        long netCapacity =
                grossCapacityMillis - blockedMillis;

        if (reservedMillis > netCapacity
                || completedMillis
                > netCapacity - reservedMillis) {

            throw new IllegalArgumentException(
                    "Ocupação superior à capacidade líquida."
            );
        }
    }

    public static OccupancyMetrics empty() {

        return new OccupancyMetrics(
                0,
                0,
                0,
                0
        );
    }

    public long netCapacityMillis() {

        return grossCapacityMillis - blockedMillis;
    }

    public long occupiedMillis() {

        return reservedMillis + completedMillis;
    }

    public long freeMillis() {

        return netCapacityMillis() - occupiedMillis();
    }

    public BigDecimal occupancyRate() {

        if (netCapacityMillis() == 0) {

            return null;
        }

        return BigDecimal.valueOf(occupiedMillis())

                .multiply(BigDecimal.valueOf(100))

                .divide(
                        BigDecimal.valueOf(netCapacityMillis()),
                        2,
                        RoundingMode.HALF_UP
                );
    }

    public OccupancyMetrics plus(
            OccupancyMetrics other
    ) {

        return new OccupancyMetrics(

                Math.addExact(
                        grossCapacityMillis,
                        other.grossCapacityMillis()
                ),

                Math.addExact(
                        blockedMillis,
                        other.blockedMillis()
                ),

                Math.addExact(
                        reservedMillis,
                        other.reservedMillis()
                ),

                Math.addExact(
                        completedMillis,
                        other.completedMillis()
                )
        );
    }
}
