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
    static void build() throws Exception {
        try (var in = RaysTest.class.getResourceAsStream("/first.parquet")) {
            List<Building> all = Store.read(InputFile.of(ByteBuffer.wrap(in.readAllBytes())));
            var known = Heights.simple(all);
            plan = new City.Plan(all, known.heights(), known.sources(), new float[all.size()]);
        }
        city = new City();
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

    /** Every wall and every roof, without the grid, in double precision. */
    private static double slow(float[] o, float[] d) {
        double best = d[2] < 0 ? -o[2] / (double) d[2] : Rays.FAR;
        for (int b = 0; b < plan.blockCount; b++) {
            double low = city.blocks.get(City.BLOCK * b);
            double high = city.blocks.get(City.BLOCK * b + 1);
            int from = city.first.get(b);
            int to = city.first.get(b + 1);
            boolean in = false;
            double roof = d[2] < 0 ? (high - o[2]) / d[2] : -1;
            double x = o[0] + d[0] * roof;
            double y = o[1] + d[1] * roof;
            for (int w = from; w < to; w++) {
                double ax = city.walls.get(4 * w);
                double ay = city.walls.get(4 * w + 1);
                double ex = city.walls.get(4 * w + 2) - ax;
                double ey = city.walls.get(4 * w + 3) - ay;
                double turn = d[0] * ey - d[1] * ex;
                double far = ((ax - o[0]) * ey - (ay - o[1]) * ex) / turn;
                double along = ((ax - o[0]) * d[1] - (ay - o[1]) * d[0]) / turn;
                double z = o[2] + d[2] * far;
                if (turn != 0 && far > 0.01 && far < best && along >= 0 && along <= 1 && z >= low && z <= high) {
                    best = far;
                }
                if (ay > y != ay + ey > y && x < ax + (y - ay) / ey * ex) {
                    in = !in;
                }
            }
            if (in && roof > 0.01 && roof < best) {
                best = roof;
            }
        }
        return best;
    }

    @Test
    void gridFindsWhatASearchOfEverythingFinds() {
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
    void gpuSeesWhatJavaSees() {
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
