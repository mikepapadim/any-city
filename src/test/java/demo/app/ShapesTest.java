package demo.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.junit.jupiter.api.Test;

class ShapesTest {

    private static final double DEGREE = Math.toRadians(1) * 6_371_008.8; // metres
    private static final double[][] OUTER = {{0, 0}, {40, 0}, {40, 30}, {0, 30}, {0, 0}};
    private static final double[][] YARD = {{10, 10}, {10, 20}, {30, 20}, {30, 10}, {10, 10}};

    /** @param rings in metres from longitude 20, latitude 60 */
    private static void polygon(ByteBuffer to, int extra, double[][]... rings) {
        to.put((byte) (to.order() == ByteOrder.LITTLE_ENDIAN ? 1 : 0)).putInt(3 + 1000 * extra).putInt(rings.length);
        for (var ring : rings) {
            to.putInt(ring.length);
            for (var point : ring) {
                to.putDouble(20 + point[0] / (DEGREE * Math.cos(Math.toRadians(60)))).putDouble(60 + point[1] / DEGREE);
                for (int i = 0; i < extra; i++) {
                    to.putDouble(7);
                }
            }
        }
    }

    private static float[] read(ByteBuffer from) {
        return new Shapes(20, 60).walls(from.array(), 0, from.position());
    }

    @Test
    void courtyardIsLeftOut() {
        for (var order : new ByteOrder[] {ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN}) {
            for (int extra = 0; extra < 2; extra++) {
                var bytes = ByteBuffer.allocate(4000).order(order);
                polygon(bytes, extra, OUTER, YARD);
                float[] walls = read(bytes);
                assertNotNull(walls);
                assertEquals(8, walls.length / 4);
                assertEquals(40 * 30 - 20 * 10, Shapes.area(walls), 1);
            }
        }
    }

    @Test
    void severalPolygonsAreOneBuilding() {
        var bytes = ByteBuffer.allocate(4000).order(ByteOrder.LITTLE_ENDIAN);
        bytes.put((byte) 1).putInt(6).putInt(2);
        polygon(bytes, 0, OUTER);
        polygon(bytes, 0, new double[][] {{100, 0}, {110, 0}, {110, 10}, {100, 0}});
        float[] walls = read(bytes);
        assertNotNull(walls);
        assertEquals(7, walls.length / 4);
        assertEquals(1200 + 50, Shapes.area(walls), 1);
    }

    @Test
    void brokenShapesAreDropped() {
        var bytes = ByteBuffer.allocate(4000).order(ByteOrder.LITTLE_ENDIAN);
        polygon(bytes, 0, OUTER, YARD);
        for (int length = 0; length < bytes.position(); length++) {
            assertNull(new Shapes(20, 60).walls(bytes.array(), 0, length), "cut after " + length + " bytes");
        }
        var point = ByteBuffer.allocate(21).order(ByteOrder.LITTLE_ENDIAN).put((byte) 1).putInt(1).putDouble(20).putDouble(60);
        assertNull(read(point));
    }
}
