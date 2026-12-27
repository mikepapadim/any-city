package demo.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SunTest {

    /** At noon the sun stands 90 degrees minus the latitude plus its declination high; the declinations are those of common tables, in a year after a leap year or two. */
    @Test
    void heightAtNoon() {
        double[][] table = {{1, -23.0}, {80, -0.1}, {121, 15.0}, {172, 23.44}, {266, -0.1}, {305, -14.5}, {355, -23.44}};
        for (double[] row : table) {
            for (double lat : new double[] {40, 52, 60}) {
                var sun = Sun.at(lat, (int) row[0], 12);
                assertEquals(90 - lat + row[1], sun.height(), 0.6, "day " + row[0] + ", latitude " + lat);
                assertEquals(180, sun.compass(), 0.1);
            }
        }
    }

    @Test
    void southOfTheEquatorItStandsInTheNorth() {
        var sun = Sun.at(-33.87, 355, 12);
        assertEquals(90 - 33.87 + 23.44, sun.height(), 0.6);
        assertTrue(Math.min(sun.compass(), 360 - sun.compass()) < 0.1);
    }

    @Test
    void risesInTheEastWhenDayAndNightAreAlike() {
        assertEquals(6, Wish.rise(40, 80), 0.1);
        assertEquals(90, Sun.at(40, 80, 6).compass(), 1);
        assertEquals(270, Sun.at(40, 80, 18).compass(), 1);
    }

    @Test
    void longestDayInAthens() {
        // 14 h 40 min of sun without the air that bends the light, see any table for 38 degrees north
        assertEquals(14.66, 24 - 2 * Wish.rise(37.98, 172), 0.1);
    }
}
