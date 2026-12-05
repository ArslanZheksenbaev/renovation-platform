package kz.stroycheck.design.estimate.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class RoomGeometryTest {

    private static final RoomGeometry.Opening DOOR = new RoomGeometry.Opening(bd("0.8"), bd("2.0"));
    private static final RoomGeometry.Opening WINDOW = new RoomGeometry.Opening(bd("1.5"), bd("1.5"));

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    @Test
    void example_of_the_tz() {
        RoomGeometry g = RoomGeometry.of(bd("5.2"), bd("3.8"), bd("2.7"), 1, 1, DOOR, WINDOW);

        assertEquals(bd("19.76"), g.floorArea());
        assertEquals(bd("19.76"), g.ceilingArea());
        assertEquals(bd("18.00"), g.perimeter());
        assertEquals(bd("44.75"), g.wallArea());
        assertEquals(bd("17.20"), g.baseboardLength());
    }

    @Test
    void no_openings_walls_are_the_perimeter_times_the_height() {
        RoomGeometry g = RoomGeometry.of(bd("5.2"), bd("3.8"), bd("2.7"), 0, 0, DOOR, WINDOW);

        assertEquals(bd("48.60"), g.wallArea());
        assertEquals(bd("18.00"), g.baseboardLength());
    }

    @Test
    void openings_larger_than_the_walls_give_zero() {
        RoomGeometry g = RoomGeometry.of(bd("0.5"), bd("0.5"), bd("1.0"), 4, 4, DOOR, WINDOW);

        assertEquals(bd("0.00"), g.wallArea());
        assertEquals(bd("0.00"), g.baseboardLength());
    }

    @Test
    void values_are_rounded_half_up_to_two_decimals() {
        RoomGeometry g = RoomGeometry.of(bd("3.333"), bd("3.333"), bd("2.5"), 0, 0, DOOR, WINDOW);

        assertEquals(bd("11.11"), g.floorArea());
    }

    @Test
    void pieces_are_rounded_up_and_at_least_one() {
        assertEquals(0, bd("10").compareTo(RoomGeometry.pieces(bd("9.88"))));
        assertEquals(0, bd("1").compareTo(RoomGeometry.pieces(bd("0.2"))));
        assertEquals(0, bd("3").compareTo(RoomGeometry.pieces(bd("3.00"))));
        assertEquals(0, bd("1").compareTo(RoomGeometry.pieces(bd("0"))));
    }
}
