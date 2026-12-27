package demo.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Random;

import dev.hardwood.InputFile;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import uk.ac.manchester.tornado.api.types.arrays.FloatArray;

/** In the city that is part of the demo, 29,422 real shapes. */
class RaysTest {

    private static City city;
    private static City.Plan plan;

    @BeforeAll
    static void read() throws Exception {
        city = new City();
        build(-73.985, 40.75);
    }

    /** The shapes of Midtown, with the roofs that they would have in some part of the world. */
    private static void build(double lon, double lat) throws Exception {
        try (var in = RaysTest.class.getResourceAsStream("/first.parquet")) {
            List<Building> all = Store.read(InputFile.of(ByteBuffer.wrap(in.readAllBytes())));
            var known = Heights.simple(all);
            plan = new City.Plan(all, known.heights(), known.sources(), new float[all.size()], lon, lat);
        }
        city.show(plan);
    }

    private static FloatArray view() {
        var view = new FloatArray(Rays.VIEW);
        view.init(0);
        view.set(Rays.TOP, plan.top);
        view.set(Rays.NOW, 100); // all have grown
        return view;
    }

    private static float march(FloatArray view, FloatArray hit, float[] o, float[] d, boolean any) {
        return Rays.march(city.walls, city.owners, city.blocks, city.first, city.cells, city.lists, city.tops, view, hit, 0, o[0], o[1], o[2], d[0], d[1], d[2], any);
    }

    private static double its(int b, int what) {
        return city.blocks.get(City.BLOCK * b + what);
    }

    private static boolean within(int from, int to, double x, double y) {
        boolean in = false;
        for (int w = from; w < to; w++) {
            double ay = city.walls.get(4 * w + 1);
            double by = city.walls.get(4 * w + 3);
            double ax = city.walls.get(4 * w);
            if (ay > y != by > y && x < ax + (y - ay) / (by - ay) * (city.walls.get(4 * w + 2) - ax)) {
                in = !in;
            }
        }
        return in;
    }

    /** The planes of a sloped roof, each as z = a + b x + c y. */
    private static double[][] planes(int b) {
        double top = its(b, 1);
        double eaves = top - its(b, City.RISE);
        double rx = its(b, City.FRAME + 2);
        double ry = its(b, City.FRAME + 3);
        double across = its(b, City.SLOPE);
        double ends = its(b, City.SLOPE + 1);
        var directions = ends > 0 ? new double[][] {{-ry, rx, across, 5}, {ry, -rx, across, 5}, {rx, ry, ends, 4}, {-rx, -ry, ends, 4}} : new double[][] {{-ry, rx, across, 5}, {ry, -rx, across, 5}};
        var planes = new double[directions.length + 1][];
        planes[0] = new double[] {top, 0, 0};
        for (int i = 0; i < directions.length; i++) {
            var to = directions[i];
            double x = its(b, City.FRAME) + to[0] * its(b, City.FRAME + (int) to[3]); // a point at the eaves
            double y = its(b, City.FRAME + 1) + to[1] * its(b, City.FRAME + (int) to[3]);
            planes[i + 1] = new double[] {eaves + to[2] * (to[0] * x + to[1] * y), -to[2] * to[0], -to[2] * to[1]};
        }
        return planes;
    }

    private static double height(int b, double x, double y) {
        if (its(b, City.ROOF) == Looks.FLAT) {
            return its(b, 1);
        }
        double lowest = Double.MAX_VALUE;
        for (var plane : planes(b)) {
            lowest = Math.min(lowest, plane[0] + plane[1] * x + plane[2] * y);
        }
        return lowest;
    }

    /** Where a ray meets a roof from outside: it meets a plane there, and no other plane is lower. */
    private static double[] roofs(int b, float[] o, float[] d) {
        if (its(b, City.ROOF) == Looks.FLAT) {
            return new double[] {d[2] < 0 ? (its(b, 1) - its(b, City.RISE) - o[2]) / d[2] : -1};
        }
        var planes = planes(b);
        var found = new double[planes.length];
        for (int i = 0; i < planes.length; i++) {
            var plane = planes[i];
            double steep = d[2] - plane[1] * d[0] - plane[2] * d[1];
            double far = (plane[0] + plane[1] * o[0] + plane[2] * o[1] - o[2]) / steep;
            double z = o[2] + d[2] * far;
            found[i] = steep < 0 && z <= height(b, o[0] + d[0] * far, o[1] + d[1] * far) + 1e-6 * Math.max(far, 1) ? far : -1;
        }
        return found;
    }

    /** Every wall and every roof, without the grid, in double precision. */
    private static double slow(float[] o, float[] d) {
        double best = d[2] < 0 ? -o[2] / (double) d[2] : Rays.FAR;
        for (int b = 0; b < plan.blockCount; b++) {
            double low = city.blocks.get(City.BLOCK * b);
            int from = city.first.get(b);
            int to = city.first.get(b + 1);
            for (int w = from; w < to; w++) {
                double ax = city.walls.get(4 * w);
                double ay = city.walls.get(4 * w + 1);
                double ex = city.walls.get(4 * w + 2) - ax;
                double ey = city.walls.get(4 * w + 3) - ay;
                double turn = d[0] * ey - d[1] * ex;
                double far = ((ax - o[0]) * ey - (ay - o[1]) * ex) / turn;
                double along = ((ax - o[0]) * d[1] - (ay - o[1]) * d[0]) / turn;
                double z = o[2] + d[2] * far;
                if (turn != 0 && far > 0.01 && far < best && along >= 0 && along <= 1 && z >= low && z <= height(b, o[0] + d[0] * far, o[1] + d[1] * far)) {
                    best = far;
                }
            }
            for (double roof : roofs(b, o, d)) {
                if (roof > 0.01 && roof < best && within(from, to, o[0] + d[0] * roof, o[1] + d[1] * roof)) {
                    best = roof;
                }
            }
        }
        return best;
    }

    @Test
    void gridFindsWhatASearchOfEverythingFinds() throws Exception {
        search();
        build(11.575, 48.137); // Munich
        long sloped = java.util.stream.IntStream.range(0, plan.blockCount).filter(b -> city.blocks.get(City.BLOCK * b + City.ROOF) > 0).count();
        System.out.println(sloped + " of " + plan.blockCount + " roofs are sloped");
        assertTrue(sloped > 1000);
        search();
        build(-73.985, 40.75);
    }

    private static void search() {
        var random = new Random(5);
        var view = view();
        var hit = new FloatArray(Rays.HIT);
        int rays = 3000;
        int wrong = 0;
        int blockedWrong = 0;
        int hits = 0;
        for (int i = 0; i < rays; i++) {
            float[] o = {(random.nextFloat() - 0.5f) * 5000, (random.nextFloat() - 0.5f) * 5000, 1 + random.nextFloat() * 400};
            double turn = random.nextDouble() * 2 * Math.PI;
            double up = random.nextDouble() * 1.4 - 1;
            float[] d = {(float) (Math.cos(turn) * Math.sqrt(1 - up * up)), (float) (Math.sin(turn) * Math.sqrt(1 - up * up)), (float) up};
            double truth = slow(o, d);
            float said = march(view, hit, o, d, false);
            boolean building = hit.get(Rays.BLOCK) >= 0;
            hits += building ? 1 : 0;
            wrong += Math.abs(said - truth) > 0.02 + truth * 1e-4 ? 1 : 0;
            blockedWrong += march(view, hit, o, d, true) < Rays.FAR != building ? 1 : 0;
        }
        System.out.printf("%d rays, %d meet a building, %d differ, %d shadows differ%n", rays, hits, wrong, blockedWrong);
        assertTrue(hits > rays / 3);
        assertTrue(wrong <= rays / 1000, wrong + " of " + rays + " rays differ"); // one at the very edge of a wall may
        assertEquals(0, blockedWrong);
    }

    @Test
    @Tag("gpu")
    void gpuSeesWhatJavaSees() throws Exception {
        compare();
        build(11.575, 48.137);
        compare();
        build(-73.985, 40.75);
    }

    private static void compare() {
        try (var eye = new Eye(city)) {
            eye.load();
            Eye.stand(eye.view, -900, -1100, 520, 0, 0, 30, 0.72f);
            eye.view.set(Rays.TOP, plan.top);
            eye.view.set(Rays.NOW, 100);
            eye.view.set(Rays.KEEP, 1);
            Sun.shine(eye, 30, 220);
            eye.look();
            var seen = eye.hits();
            var hit = new FloatArray(Rays.HIT);
            int wrong = 0;
            int dots = 0;
            int buildings = 0;
            for (int y = 3; y < Eye.HEIGHT; y += 7) {
                for (int x = 3; x < Eye.WIDTH; x += 7) {
                    float across = ((x + 0.5f) / Eye.WIDTH * 2 - 1) * 0.72f;
                    float over = (1 - (y + 0.5f) / Eye.HEIGHT * 2) * 0.72f * Eye.HEIGHT / Eye.WIDTH;
                    var d = new float[3];
                    for (int i = 0; i < 3; i++) {
                        d[i] = eye.view.get(Rays.AHEAD + i) + across * eye.view.get(Rays.RIGHT + i) + over * eye.view.get(Rays.UP + i);
                    }
                    float length = (float) Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
                    for (int i = 0; i < 3; i++) {
                        d[i] /= length;
                    }
                    float t = march(eye.view, hit, new float[] {eye.view.get(0), eye.view.get(1), eye.view.get(2)}, d, false);
                    int at = Rays.HIT * (y * Eye.WIDTH + x);
                    dots++;
                    buildings += hit.get(Rays.BLOCK) >= 0 ? 1 : 0;
                    if (hit.get(Rays.BLOCK) != seen.get(at + Rays.BLOCK) || Math.abs(t - seen.get(at + Rays.T)) > 0.05f + t * 1e-4f) {
                        wrong++;
                    }
                }
            }
            System.out.printf("%d dots, %d show a building, %d differ between GPU and Java%n", dots, buildings, wrong);
            assertTrue(buildings > dots / 3);
            assertTrue(wrong <= dots / 500, wrong + " of " + dots + " dots differ");
        }
    }
}
