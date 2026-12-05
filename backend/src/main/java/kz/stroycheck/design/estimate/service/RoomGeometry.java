package kz.stroycheck.design.estimate.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Areas and lengths of a room by TZ-10, p. 4.2. Pure, {@link BigDecimal}, {@link RoundingMode#HALF_UP}, 2 decimals.
 *
 * @param floorArea    S_floor = L * W
 * @param wallArea     S_walls = P * H - doors - windows, not less than 0
 * @param ceilingArea  S_ceil = L * W
 * @param perimeter    P = 2 * (L + W)
 * @param baseboardLength P_base = P - doors * door width, not less than 0
 */
public record RoomGeometry(
        BigDecimal lengthM,
        BigDecimal widthM,
        BigDecimal heightM,
        BigDecimal floorArea,
        BigDecimal wallArea,
        BigDecimal ceilingArea,
        BigDecimal perimeter,
        BigDecimal baseboardLength) {

    /** Sizes of a door or a window, m. */
    public record Opening(BigDecimal widthM, BigDecimal heightM) {
        BigDecimal area() {
            return widthM.multiply(heightM);
        }
    }

    public static RoomGeometry of(
            BigDecimal length,
            BigDecimal width,
            BigDecimal height,
            int doors,
            int windows,
            Opening door,
            Opening window) {
        BigDecimal floor = scale(length.multiply(width));
        BigDecimal perimeter = scale(BigDecimal.TWO.multiply(length.add(width)));
        BigDecimal walls = perimeter
                .multiply(height)
                .subtract(door.area().multiply(BigDecimal.valueOf(doors)))
                .subtract(window.area().multiply(BigDecimal.valueOf(windows)));
        BigDecimal baseboard = perimeter.subtract(door.widthM().multiply(BigDecimal.valueOf(doors)));
        return new RoomGeometry(
                scale(length),
                scale(width),
                scale(height),
                floor,
                scale(nonNegative(walls)),
                floor,
                perimeter,
                scale(nonNegative(baseboard)));
    }

    /** Pieces are whole: rounded up and at least 1. */
    public static BigDecimal pieces(BigDecimal quantity) {
        BigDecimal rounded = quantity.setScale(0, RoundingMode.CEILING);
        return rounded.max(BigDecimal.ONE);
    }

    private static BigDecimal nonNegative(BigDecimal value) {
        return value.signum() < 0 ? BigDecimal.ZERO : value;
    }

    private static BigDecimal scale(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
