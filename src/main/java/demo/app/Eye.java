package demo.app;

import uk.ac.manchester.tornado.api.GridScheduler;
import uk.ac.manchester.tornado.api.KernelContext;
import uk.ac.manchester.tornado.api.TaskGraph;
import uk.ac.manchester.tornado.api.TornadoExecutionPlan;
import uk.ac.manchester.tornado.api.TornadoExecutionResult;
import uk.ac.manchester.tornado.api.WorkerGrid1D;
import uk.ac.manchester.tornado.api.WorkerGrid2D;
import uk.ac.manchester.tornado.api.enums.DataTransferMode;
import uk.ac.manchester.tornado.api.exceptions.TornadoExecutionPlanException;
import uk.ac.manchester.tornado.api.types.arrays.FloatArray;
import uk.ac.manchester.tornado.api.types.arrays.IntArray;

/** Turns a {@link City} into pictures. The city goes to the GPU when it changes; for each picture only the view does. */
final class Eye implements AutoCloseable {

    private static final int SCALE = Integer.getInteger("eye.scale", 1); // 3 for a film in 4K; the page wants 1
    static final int WIDTH = 1280 * SCALE;
    static final int HEIGHT = 720 * SCALE;
    private static final int DOTS = WIDTH * HEIGHT;

    final FloatArray view = new FloatArray(Rays.VIEW);
    private final FloatArray before = new FloatArray(Rays.VIEW);
    final IntArray picture = new IntArray(DOTS);
    final FloatArray hit = new FloatArray(Rays.HIT * DOTS);
    private final TornadoExecutionPlan plan;
    private TornadoExecutionResult last;

    Eye(City city) {
        var context = new KernelContext();
        var fallen = new FloatArray(4 * DOTS);
        var past = new FloatArray(4 * DOTS);
        var depth = new FloatArray(DOTS);
        var a = new FloatArray(4 * DOTS);
        var b = new FloatArray(4 * DOTS);
        var settled = new FloatArray(3 * DOTS);
        // tag::plan[]
        var load = new TaskGraph("load")
                .transferToDevice(DataTransferMode.EVERY_EXECUTION, city.walls, city.owners, city.blocks, city.first, city.cells, city.lists, city.tops)
                .task("touch", Eye::touch, context, city.walls, city.owners, city.blocks, city.first, city.cells, city.lists, city.tops)
                .persistOnDevice(city.walls, city.owners, city.blocks, city.first, city.cells, city.lists, city.tops);
        var look = new TaskGraph("look")
                .consumeFromDevice("load", city.walls, city.owners, city.blocks, city.first, city.cells, city.lists, city.tops)
                .transferToDevice(DataTransferMode.FIRST_EXECUTION, hit, fallen, past, depth, a, b, settled)
                .transferToDevice(DataTransferMode.EVERY_EXECUTION, view, before)
                .task("light", Rays::light, context, city.walls, city.owners, city.blocks, city.first, city.cells, city.lists, city.tops, view, hit, fallen, WIDTH, HEIGHT)
                .task("steady", Light::steady, context, view, before, hit, fallen, past, depth, a, WIDTH, HEIGHT)
                .task("remember", Light::remember, context, hit, a, past, depth)
                .task("smooth1", Light::smooth, context, hit, a, b, 1, WIDTH, HEIGHT)
                .task("smooth2", Light::smooth, context, hit, b, a, 2, WIDTH, HEIGHT)
                .task("smooth3", Light::smooth, context, hit, a, b, 4, WIDTH, HEIGHT)
                .task("print", Light::print, context, view, hit, b, settled, picture)
                .transferToHost(DataTransferMode.EVERY_EXECUTION, picture)
                .transferToHost(DataTransferMode.UNDER_DEMAND, hit);
        // end::plan[]
        var grids = new GridScheduler();
        grids.addWorkerGrid("load.touch", new WorkerGrid1D(1));
        for (String task : new String[] {"light", "steady", "smooth1", "smooth2", "smooth3"}) {
            var screen = new WorkerGrid2D(WIDTH, HEIGHT);
            screen.setLocalWork(8, 8, 1);
            grids.addWorkerGrid("look." + task, screen);
        }
        grids.addWorkerGrid("look.remember", new WorkerGrid1D(DOTS));
        grids.addWorkerGrid("look.print", new WorkerGrid1D(DOTS));
        plan = new TornadoExecutionPlan(load.snapshot(), look.snapshot()).withGridScheduler(grids);
    }

    /** Does nothing that matters, but a plan needs a task to bring data to the GPU. */
    static void touch(KernelContext context, FloatArray walls, IntArray owners, FloatArray blocks, IntArray first, IntArray cells, IntArray lists, FloatArray tops) {
        int i = context.globalIdx;
        walls.set(i, walls.get(i));
        owners.set(i, owners.get(i));
        blocks.set(i, blocks.get(i));
        first.set(i, first.get(i));
        cells.set(i, cells.get(i));
        lists.set(i, lists.get(i));
        tops.set(i, tops.get(i));
    }

    void load() {
        plan.withGraph(0).execute();
    }

    void look() {
        last = plan.withGraph(1).execute();
        for (int i = 0; i < Rays.VIEW; i++) {
            before.set(i, view.get(i));
        }
    }

    /** What each dot of the last picture shows. Only for tests: it is much data. */
    FloatArray hits() {
        last.transferToHost(hit);
        return hit;
    }

    /** Where the eye is, and where it looks. */
    static void stand(FloatArray view, float x, float y, float z, float toX, float toY, float toZ, float lens) {
        float ax = toX - x;
        float ay = toY - y;
        float az = toZ - z;
        float length = (float) Math.sqrt(ax * ax + ay * ay + az * az);
        ax /= length;
        ay /= length;
        az /= length;
        float flat = (float) Math.sqrt(ax * ax + ay * ay);
        float rx = ay / flat;
        float ry = -ax / flat;
        set(view, Rays.X, x, y, z);
        set(view, Rays.AHEAD, ax, ay, az);
        set(view, Rays.RIGHT, rx, ry, 0);
        set(view, Rays.UP, ry * az, -rx * az, rx * ay - ry * ax);
        view.set(Rays.LENS, lens);
    }

    private static void set(FloatArray view, int at, float a, float b, float c) {
        view.set(at, a);
        view.set(at + 1, b);
        view.set(at + 2, c);
    }

    void set(int at, float a, float b, float c) {
        set(view, at, a, b, c);
    }

    String device() {
        return plan.getDevice(0).getPhysicalDevice().getDeviceName();
    }

    @Override
    public void close() {
        try {
            plan.close();
        } catch (TornadoExecutionPlanException e) {
            throw new IllegalStateException("could not release the GPU", e);
        }
    }
}
