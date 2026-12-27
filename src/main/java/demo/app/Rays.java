package demo.app;

import uk.ac.manchester.tornado.api.KernelContext;
import uk.ac.manchester.tornado.api.math.TornadoMath;
import uk.ac.manchester.tornado.api.types.arrays.FloatArray;
import uk.ac.manchester.tornado.api.types.arrays.IntArray;

/** Follows light through a city. */
final class Rays {

    // the view
    static final int X = 0; // where the eye is
    static final int RIGHT = 3;
    static final int UP = 6;
    static final int AHEAD = 9;
    static final int LENS = 12; // half the width of the picture, at distance 1
    static final int FRAME = 13;
    static final int SUN = 14; // direction
    static final int SUNLIGHT = 17;
    static final int ZENITH = 20;
    static final int HORIZON = 23;
    static final int EXPOSURE = 26;
    static final int NIGHT = 27; // 0 by day, 1 when windows are lit
    static final int GUESSES = 28; // 1 shows which heights are guessed
    static final int TOP = 29; // of the highest building
    static final int KEEP = 30; // how many frames of light to remember
    static final int NOW = 31; // seconds, for buildings that grow
    static final int JITTER = 32; // 1 to look at another spot of the dot each time, when the eye stands still
    static final int STILL = 33; // how many pictures it has stood still
    static final int VIEW = 34;

    // what a dot shows
    static final int T = 0;
    static final int NX = 1;
    static final int NY = 2;
    static final int NZ = 3;
    static final int BLOCK = 4; // -1: the ground
    static final int ALONG = 5; // metres along the wall
    static final int COLOUR = 6;
    static final int GLOW = 9;
    static final int SECOND = 12; // the first six again, for the ray that left from there
    static final int HIT = 18;

    static final float FAR = 1e9f;

    private Rays() {
    }

    // tag::march[]
    /**
     * One ray. It walks over the map from square to square, and looks only at the walls and roofs in a square whose highest point it is below.
     *
     * @param any
     *     whether it is enough to know that something is in the way
     * @return how far it came
     */
    static float march(FloatArray walls, IntArray owners, FloatArray blocks, IntArray first, IntArray cells, IntArray lists, FloatArray tops, FloatArray view, FloatArray hit, int at,
            float ox, float oy, float oz, float dx, float dy, float dz, boolean any) {
        float best = dz < -1e-6f ? -oz / dz : FAR; // the ground
        int block = -1;
        int wall = -1;
        dx = TornadoMath.abs(dx) < 1e-6f ? 1e-6f : dx;
        dy = TornadoMath.abs(dy) < 1e-6f ? 1e-6f : dy;
        // from where to where it is above the city
        float ax = (-City.EDGE - ox) / dx;
        float bx = (City.EDGE - ox) / dx;
        float ay = (-City.EDGE - oy) / dy;
        float by = (City.EDGE - oy) / dy;
        float t = TornadoMath.max(TornadoMath.max(TornadoMath.min(ax, bx), TornadoMath.min(ay, by)), 0);
        float end = TornadoMath.min(TornadoMath.max(ax, bx), TornadoMath.max(ay, by));
        float highest = view.get(TOP);
        if (dz < -1e-6f) {
            t = TornadoMath.max(t, (highest - oz) / dz);
        } else if (dz > 1e-6f) {
            end = TornadoMath.min(end, (highest - oz) / dz);
        } else if (oz > highest) {
            end = -1;
        }
        end = TornadoMath.min(end, best);
        int cx = TornadoMath.min(TornadoMath.max((int) ((ox + dx * t + City.EDGE) / City.CELL), 0), City.CELLS - 1);
        int cy = TornadoMath.min(TornadoMath.max((int) ((oy + dy * t + City.EDGE) / City.CELL), 0), City.CELLS - 1);
        int stepX = dx > 0 ? 1 : -1;
        int stepY = dy > 0 ? 1 : -1;
        float perX = TornadoMath.abs(City.CELL / dx);
        float perY = TornadoMath.abs(City.CELL / dy);
        float nextX = ((cx + (dx > 0 ? 1 : 0)) * City.CELL - City.EDGE - ox) / dx;
        float nextY = ((cy + (dy > 0 ? 1 : 0)) * City.CELL - City.EDGE - oy) / dy;
        boolean going = t < end;
        while (going) {
            float out = TornadoMath.min(TornadoMath.min(nextX, nextY), end);
            int cell = cy * City.CELLS + cx;
            float lowest = oz + dz * (dz < 0 ? out : t);
            if (lowest <= tops.get(cell)) {
                int middle = cells.get(2 * cell + 1);
                int last = cells.get(2 * cell + 2);
                for (int i = cells.get(2 * cell); i < middle; i++) {
                    int w = lists.get(i);
                    float ex = walls.get(4 * w + 2) - walls.get(4 * w);
                    float ey = walls.get(4 * w + 3) - walls.get(4 * w + 1);
                    float px = walls.get(4 * w) - ox;
                    float py = walls.get(4 * w + 1) - oy;
                    float turn = dx * ey - dy * ex;
                    float far = (px * ey - py * ex) / turn;
                    float along = (px * dy - py * dx) / turn;
                    if (turn != 0 && far > 0.01f && far < best && along >= 0 && along <= 1) {
                        int its = City.BLOCK * owners.get(w);
                        float z = oz + dz * far;
                        float grown = grown(blocks, view, its);
                        if (z >= blocks.get(its) * grown && z <= blocks.get(its + 1) * grown) {
                            best = far;
                            block = owners.get(w);
                            wall = w;
                        }
                    }
                }
                if (dz < -1e-6f) {
                    for (int i = middle; i < last; i++) {
                        int entry = lists.get(i);
                        int b = entry < 0 ? -1 - entry : entry;
                        float far = (blocks.get(City.BLOCK * b + 1) * grown(blocks, view, City.BLOCK * b) - oz) / dz;
                        if (far > 0.01f && far < best && far >= t - 0.01f && far <= out + 0.01f) {
                            boolean in = entry < 0;
                            if (!in) {
                                float x = ox + dx * far;
                                float y = oy + dy * far;
                                int until = first.get(b + 1);
                                for (int w = first.get(b); w < until; w++) {
                                    float y0 = walls.get(4 * w + 1);
                                    float y1 = walls.get(4 * w + 3);
                                    if ((y0 > y) != (y1 > y)) {
                                        float x0 = walls.get(4 * w);
                                        if (x < x0 + (y - y0) / (y1 - y0) * (walls.get(4 * w + 2) - x0)) {
                                            in = !in;
                                        }
                                    }
                                }
                            }
                            if (in) {
                                best = far;
                                block = b;
                                wall = -1;
                            }
                        }
                    }
                }
            }
            going = best > out && out < end && !(any && block >= 0);
            t = out;
            if (nextX < nextY) {
                nextX += perX;
                cx += stepX;
            } else {
                nextY += perY;
                cy += stepY;
            }
            going = going && cx >= 0 && cy >= 0 && cx < City.CELLS && cy < City.CELLS;
        }
        if (!any) {
            float nx = 0;
            float ny = 0;
            float nz = 1;
            float along = 0;
            if (wall >= 0) {
                float ex = walls.get(4 * wall + 2) - walls.get(4 * wall);
                float ey = walls.get(4 * wall + 3) - walls.get(4 * wall + 1);
                float length = TornadoMath.sqrt(ex * ex + ey * ey);
                float side = ey * dx - ex * dy > 0 ? -1 : 1; // towards the ray
                nx = side * ey / length;
                ny = -side * ex / length;
                nz = 0;
                along = ((ox + dx * best - walls.get(4 * wall)) * ex + (oy + dy * best - walls.get(4 * wall + 1)) * ey) / length;
            }
            hit.set(at + T, best);
            hit.set(at + NX, nx);
            hit.set(at + NY, ny);
            hit.set(at + NZ, nz);
            hit.set(at + BLOCK, block);
            hit.set(at + ALONG, along);
        }
        return any && block < 0 ? FAR : best;
    }
    // end::march[]

    /** The block at a spot of the picture, or -1. The same ray as in the kernel, but run by the CPU. */
    static int find(City city, FloatArray view, float across, float down) {
        float right = (across * 2 - 1) * view.get(LENS);
        float over = (1 - down * 2) * view.get(LENS) * Eye.HEIGHT / Eye.WIDTH;
        float dx = view.get(AHEAD) + right * view.get(RIGHT) + over * view.get(UP);
        float dy = view.get(AHEAD + 1) + right * view.get(RIGHT + 1) + over * view.get(UP + 1);
        float dz = view.get(AHEAD + 2) + right * view.get(RIGHT + 2) + over * view.get(UP + 2);
        var hit = new FloatArray(HIT);
        march(city.walls, city.owners, city.blocks, city.first, city.cells, city.lists, city.tops, view, hit, 0, view.get(X), view.get(X + 1), view.get(X + 2), dx, dy, dz, false);
        return (int) hit.get(BLOCK);
    }

    /** New buildings rise out of the ground: how much of this one there is, 0 to 1. */
    static float grown(FloatArray blocks, FloatArray view, int its) {
        float part = TornadoMath.clamp((view.get(NOW) - blocks.get(its + 6)) * 0.8f, 0, 1);
        return part * part * (3 - 2 * part);
    }

    /** A number between 0 and 1 that looks random. */
    static float chance(int seed) {
        int x = seed * 0x2c1b3c6d + 0x5bd1e995;
        x = (x ^ (x >>> 15)) * 0x297a2d39;
        x = (x ^ (x >>> 12)) * 0x1b873593;
        x = x ^ (x >>> 16);
        return (x & 0xffffff) / 16777216f;
    }

    /** @param i 0 red, 1 green, 2 blue */
    static float sky(FloatArray view, int i, float dx, float dy, float dz) {
        float up = TornadoMath.max(dz, 0);
        float low = TornadoMath.exp(-up * 5);
        float toSun = TornadoMath.max(dx * view.get(SUN) + dy * view.get(SUN + 1) + dz * view.get(SUN + 2), 0);
        float halo = toSun * toSun;
        halo = halo * halo * halo * halo;
        return view.get(ZENITH + i) * (1 - low) + view.get(HORIZON + i) * low + 0.03f * view.get(SUNLIGHT + i) * halo * (0.3f + low);
    }

    // tag::light[]
    /** What one dot of the picture shows, and how much light falls there: from the sun, from the sky, and from the houses around. */
    static void light(KernelContext context, FloatArray walls, IntArray owners, FloatArray blocks, IntArray first, IntArray cells, IntArray lists, FloatArray tops, FloatArray view, FloatArray hit,
            FloatArray fallen, int width, int height) {
        int dot = context.globalIdy * width + context.globalIdx;
        int at = HIT * dot;
        int seed = dot * 7 + (int) view.get(FRAME) * 0x3ade68b1;
        float across = ((context.globalIdx + 0.5f + view.get(JITTER) * (chance(seed + 5) - 0.5f)) / width * 2 - 1) * view.get(LENS);
        float over = (1 - (context.globalIdy + 0.5f + view.get(JITTER) * (chance(seed + 6) - 0.5f)) / height * 2) * view.get(LENS) * height / width;
        float dx = view.get(AHEAD) + across * view.get(RIGHT) + over * view.get(UP);
        float dy = view.get(AHEAD + 1) + across * view.get(RIGHT + 1) + over * view.get(UP + 1);
        float dz = view.get(AHEAD + 2) + across * view.get(RIGHT + 2) + over * view.get(UP + 2);
        float length = TornadoMath.sqrt(dx * dx + dy * dy + dz * dz);
        dx /= length;
        dy /= length;
        dz /= length;
        float t = march(walls, owners, blocks, first, cells, lists, tops, view, hit, at, view.get(X), view.get(X + 1), view.get(X + 2), dx, dy, dz, false);
        if (t >= FAR) {
            for (int i = 0; i < 3; i++) {
                hit.set(at + COLOUR + i, 0);
                hit.set(at + GLOW + i, sky(view, i, dx, dy, dz));
                fallen.set(4 * dot + i, 0);
            }
            return;
        }
        float nx = hit.get(at + NX);
        float ny = hit.get(at + NY);
        float nz = hit.get(at + NZ);
        float x = view.get(X) + dx * t + nx * 0.03f;
        float y = view.get(X + 1) + dy * t + ny * 0.03f;
        float z = view.get(X + 2) + dz * t + nz * 0.03f;
        surface(blocks, view, hit, at, x, y, z, t);

        // the sun is a disc, so shadows are soft at the end
        float sx = view.get(SUN) + (chance(seed) - 0.5f) * 0.012f;
        float sy = view.get(SUN + 1) + (chance(seed + 1) - 0.5f) * 0.012f;
        float sz = view.get(SUN + 2) + (chance(seed + 2) - 0.5f) * 0.012f;
        float facing = nx * sx + ny * sy + nz * sz;
        float sun = 0;
        if (facing > 0 && sz > 0 && view.get(SUNLIGHT) > 0.001f) {
            sun = march(walls, owners, blocks, first, cells, lists, tops, view, hit, at, x, y, z, sx, sy, sz, true) >= FAR ? facing : 0;
        }

        // one ray in any direction, more often straight away from the surface
        float turn = 6.2831853f * chance(seed + 3);
        float up = 1 - 2 * chance(seed + 4);
        float around = TornadoMath.sqrt(TornadoMath.max(1 - up * up, 0));
        float bx = nx + around * TornadoMath.cos(turn);
        float by = ny + around * TornadoMath.sin(turn);
        float bz = nz + up;
        length = TornadoMath.sqrt(bx * bx + by * by + bz * bz) + 1e-6f;
        bx /= length;
        by /= length;
        bz /= length;
        int second = at + SECOND;
        float far = march(walls, owners, blocks, first, cells, lists, tops, view, hit, second, x, y, z, bx, by, bz, false);
        float bounced = 0;
        float tint = 0;
        if (far < FAR) {
            tint = 0.42f;
            float mx = hit.get(second + NX);
            float my = hit.get(second + NY);
            float mz = hit.get(second + NZ);
            float there = mx * view.get(SUN) + my * view.get(SUN + 1) + mz * view.get(SUN + 2);
            if (there > 0 && view.get(SUN + 2) > 0 && view.get(SUNLIGHT) > 0.001f) {
                bounced = march(walls, owners, blocks, first, cells, lists, tops, view, hit, second, x + bx * far + mx * 0.03f, y + by * far + my * 0.03f, z + bz * far + mz * 0.03f, view.get(SUN), view.get(SUN + 1), view.get(SUN + 2), true) >= FAR ? there : 0;
            }
        }
        for (int i = 0; i < 3; i++) {
            float open = far >= FAR ? sky(view, i, bx, by, bz) : tint * (bounced * view.get(SUNLIGHT + i) + 0.35f * view.get(ZENITH + i));
            fallen.set(4 * dot + i, sun * view.get(SUNLIGHT + i) + open);
        }
    }
    // end::light[]

    /** Colour of the spot, and what shines there by itself: windows, once it is dark. */
    static void surface(FloatArray blocks, FloatArray view, FloatArray hit, int at, float x, float y, float z, float t) {
        int block = (int) hit.get(at + BLOCK);
        float r = 0.15f;
        float g = 0.155f;
        float b = 0.16f;
        float lit = 0;
        if (block >= 0) {
            int its = City.BLOCK * block;
            r = blocks.get(its + 2);
            g = blocks.get(its + 3);
            b = blocks.get(its + 4);
            float source = blocks.get(its + 5);
            if (hit.get(at + NZ) > 0.5f) {
                float grey = 0.30f + 0.12f * chance(block * 31 + 7); // roofs are more alike than walls
                r = 0.35f * r + 0.65f * grey;
                g = 0.35f * g + 0.62f * grey;
                b = 0.35f * b + 0.62f * grey;
            } else {
                float along = hit.get(at + ALONG) / 3.1f;
                float level = z / 3.2f;
                int column = (int) TornadoMath.floor(along);
                int floor = (int) TornadoMath.floor(level);
                float u = along - column;
                float v = level - floor;
                float near = TornadoMath.clamp(1.6f - t / 900, 0, 1); // far away, a window is smaller than a dot
                boolean window = u > 0.25f && u < 0.75f && v > 0.3f && v < 0.8f && z < blocks.get(its + 1) * grown(blocks, view, its) - 0.6f;
                float glass = near * (window ? 0.62f : 0) + (1 - near) * 0.155f;
                r *= 1 - glass;
                g *= 1 - glass * 0.92f;
                b *= 1 - glass * 0.80f;
                boolean home = chance(block * 7919 + floor * 104729 + column * 1299709) < 0.34f;
                float some = chance(block * 7919 + (floor >> 1) * 7307 + (column >> 2) * 15731); // far away, a few windows together
                lit = view.get(NIGHT) * (near * (window && home ? 1 : 0) + (1 - near) * (some < 0.18f ? 0.30f : some < 0.5f ? 0.06f : 0.004f));
            }
            if (view.get(GUESSES) > 0.5f) {
                float grey = (r + g + b) / 3;
                r = grey * (source > 1.5f ? 1.25f : source > 0.5f ? 1.15f : 0.55f);
                g = grey * (source > 1.5f ? 0.50f : source > 0.5f ? 0.95f : 0.85f);
                b = grey * (source > 1.5f ? 0.30f : source > 0.5f ? 0.35f : 1.20f);
            }
        }
        hit.set(at + COLOUR, r);
        hit.set(at + COLOUR + 1, g);
        hit.set(at + COLOUR + 2, b);
        hit.set(at + GLOW, 1.05f * lit);
        hit.set(at + GLOW + 1, 0.64f * lit);
        hit.set(at + GLOW + 2, 0.25f * lit);
    }
}
