package demo.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LooksTest {

    private static float[] rectangle(float length, float width, double turn) {
        float[][] corner = {{0, 0}, {length, 0}, {length, width}, {0, width}};
        var walls = new float[16];
        for (int i = 0; i < 4; i++) {
            for (int end = 0; end < 2; end++) {
                float[] c = corner[(i + end) % 4];
                walls[4 * i + 2 * end] = (float) (c[0] * Math.cos(turn) - c[1] * Math.sin(turn));
                walls[4 * i + 2 * end + 1] = (float) (c[0] * Math.sin(turn) + c[1] * Math.cos(turn));
            }
        }
        return walls;
    }

    @Test
    void frameFitsATurnedHouse() {
        for (double turn = 0; turn < 3; turn += 0.37) {
            var frame = Looks.Frame.of(rectangle(14, 8, turn));
            assertEquals(7, frame.length(), 0.01);
            assertEquals(4, frame.width(), 0.01);
            assertEquals(1, frame.full(), 0.01);
            assertEquals(1, Math.abs(frame.ax() * Math.cos(turn) + frame.ay() * Math.sin(turn)), 0.001);
        }
    }

    @Test
    void whatIsMappedCounts() {
        var looks = new Looks(23.73, 37.98); // Athens, where most roofs are flat
        for (int i = 0; i < 50; i++) {
            float[] walls = rectangle(12 + i * 0.1f, 8, i);
            var house = new Building(walls, 7, 0, 2, null, null, Building.WHOLE, "gabled", "brick", "#803020", null);
            assertEquals(Looks.GABLED, looks.roof(house, Looks.Frame.of(walls), 7, i));
            assertEquals(Looks.BRICK, looks.facade(house, 7, i));
            float[] colour = looks.colour(house, Looks.BRICK, i);
            assertTrue(colour[0] > colour[1] && colour[1] >= colour[2]);
        }
    }

    @Test
    void nonsenseIsNoColour() {
        for (String text : new String[] {null, "", "#12", "#gggggg", "red;blue", "javascript:"}) {
            assertNull(Looks.colour(text));
        }
        assertEquals(3, Looks.colour("#fff").length);
    }
}
