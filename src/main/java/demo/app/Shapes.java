package demo.app;

import java.util.Arrays;

/** Reads outlines in WKB, the format of the geometry column, and turns degrees into metres. Hardwood hands out the bytes as they are. */
final class Shapes {

    private static final double EARTH = 6_371_008.8;

    private final double lon;
    private final double lat;
    private final double perLon;
    private final double perLat = Math.toRadians(1) * EARTH;
    private byte[] bytes;
    private int at;
    private int end;
    private boolean little;
    private float[] walls = new float[256];
    private int count;

    Shapes(double lon, double lat) {
        this.lon = lon;
        this.lat = lat;
        this.perLon = perLat * Math.cos(Math.toRadians(lat));
    }

    /** @return x and y of both ends of each wall, or null for a shape that is no outline or is broken */
    float[] walls(byte[] bytes, int start, int end) {
        this.bytes = bytes;
        this.at = start;
        this.end = end;
        count = 0;
        try {
            if (!shape(0) || at != end || count < 12) {
                return null;
            }
        } catch (IndexOutOfBoundsException e) {
            return null;
        }
        return Arrays.copyOf(walls, count);
    }

    private boolean shape(int depth) {
        little = take() == 1;
        int type = integer();
        int numbers = 2;
        if ((type & 0x80000000) != 0) { // the way of PostGIS to say that there is a height
            numbers++;
        }
        if ((type & 0x40000000) != 0) {
            numbers++;
        }
        if ((type & 0x20000000) != 0) {
            integer();
        }
        type &= 0x1fffffff;
        numbers += type >= 3000 ? 2 : type >= 1000 ? 1 : 0; // the way of the standard
        type %= 1000;
        if (type == 6 && depth == 0) {
            int parts = integer();
            for (int i = 0; i < parts; i++) {
                if (!shape(1)) {
                    return false;
                }
            }
            return true;
        }
        if (type != 3) {
            return false;
        }
        int rings = integer();
        for (int i = 0; i < rings; i++) {
            ring(numbers);
        }
        return true;
    }

    private void ring(int numbers) {
        int points = integer();
        float firstX = 0;
        float firstY = 0;
        float x = 0;
        float y = 0;
        for (int i = 0; i < points; i++) {
            float nextX = (float) ((real() - lon) * perLon);
            float nextY = (float) ((real() - lat) * perLat);
            for (int j = 2; j < numbers; j++) {
                real();
            }
            if (i == 0) {
                firstX = nextX;
                firstY = nextY;
            } else {
                wall(x, y, nextX, nextY);
            }
            x = nextX;
            y = nextY;
        }
        wall(x, y, firstX, firstY); // nothing if it is closed already
    }

    private void wall(float x, float y, float nextX, float nextY) {
        if (x == nextX && y == nextY) {
            return;
        }
        if (count + 4 > walls.length) {
            walls = Arrays.copyOf(walls, 2 * walls.length);
        }
        walls[count++] = x;
        walls[count++] = y;
        walls[count++] = nextX;
        walls[count++] = nextY;
    }

    private int take() {
        if (at >= end) {
            throw new IndexOutOfBoundsException();
        }
        return bytes[at++] & 0xff;
    }

    private int integer() {
        int a = take();
        int b = take();
        int c = take();
        int d = take();
        return little ? d << 24 | c << 16 | b << 8 | a : a << 24 | b << 16 | c << 8 | d;
    }

    private double real() {
        long a = integer() & 0xffffffffL;
        long b = integer() & 0xffffffffL;
        return Double.longBitsToDouble(little ? b << 32 | a : a << 32 | b);
    }

    /** Twice the area would be the sum over all walls; courtyards run the other way or not, so the outer ring is assumed to be the largest. */
    static float area(float[] walls) {
        double sum = 0;
        for (int i = 0; i < walls.length; i += 4) {
            sum += (double) walls[i] * walls[i + 3] - (double) walls[i + 2] * walls[i + 1];
        }
        return (float) Math.abs(sum / 2);
    }
}
