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
    static final int SIDE = 6; // 1 or -1: whether the wall runs to the left or to the right, seen from outside
    static final int LENGTH = 7; // of the wall
    static final int COLOUR = 8;
    static final int GLOW = 11;
    static final int SECOND = 14; // the first eight again, for the ray that left from there
    static final int MIRROR = 22; // how much glass there throws back
    static final int HIT = 23;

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
                        if (z >= blocks.get(its) * grown && z <= roof(blocks, its, ox + dx * far, oy + dy * far) * grown) {
                            best = far;
                            block = owners.get(w);
                            wall = w;
                        }
                    }
                }
                    for (int i = middle; i < last; i++) {
                        int entry = lists.get(i);
                        int b = entry < 0 ? -1 - entry : entry;
                        int its = City.BLOCK * b;
                        float far = -1;
                        if (blocks.get(its + City.ROOF) > 0.5f) {
                            far = meet(blocks, its, grown(blocks, view, its), ox, oy, oz, dx, dy, dz);
                        } else if (dz < -1e-6f) {
                            far = ((blocks.get(its + 1) - blocks.get(its + City.RISE)) * grown(blocks, view, its) - oz) / dz;
                        }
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
            float side = 1;
            float length = 0;
            if (wall >= 0) {
                float ex = walls.get(4 * wall + 2) - walls.get(4 * wall);
                float ey = walls.get(4 * wall + 3) - walls.get(4 * wall + 1);
                length = TornadoMath.sqrt(ex * ex + ey * ey);
                side = ey * dx - ex * dy > 0 ? -1 : 1; // towards the ray
                nx = side * ey / length;
                ny = -side * ex / length;
                nz = 0;
                along = ((ox + dx * best - walls.get(4 * wall)) * ex + (oy + dy * best - walls.get(4 * wall + 1)) * ey) / length;
            } else if (block >= 0 && blocks.get(City.BLOCK * block + City.ROOF) > 0.5f) { // which side of the roof is it?
                int its = City.BLOCK * block;
                float x = ox + dx * best - blocks.get(its + City.FRAME);
                float y = oy + dy * best - blocks.get(its + City.FRAME + 1);
                float rx = blocks.get(its + City.FRAME + 2);
                float ry = blocks.get(its + City.FRAME + 3);
                float u = x * rx + y * ry;
                float v = y * rx - x * ry;
                float slope = blocks.get(its + City.SLOPE);
                float ends = blocks.get(its + City.SLOPE + 1);
                float upV = slope * (blocks.get(its + City.FRAME + 5) - TornadoMath.abs(v));
                float upU = ends > 0 ? ends * (blocks.get(its + City.FRAME + 4) - TornadoMath.abs(u)) : FAR;
                if (TornadoMath.min(upU, upV) < blocks.get(its + City.RISE) + 0.001f) {
                    if (upV <= upU) {
                        float way = v > 0 ? slope : -slope;
                        nx = -ry * way;
                        ny = rx * way;
                        along = u;
                    } else {
                        float way = u > 0 ? ends : -ends;
                        nx = rx * way;
                        ny = ry * way;
                        along = v;
                    }
                    nz = 1 / TornadoMath.sqrt(1 + nx * nx + ny * ny);
                    nx *= nz;
                    ny *= nz;
                }
            }
            hit.set(at + T, best);
            hit.set(at + NX, nx);
            hit.set(at + NY, ny);
            hit.set(at + NZ, nz);
            hit.set(at + BLOCK, block);
            hit.set(at + ALONG, along);
            hit.set(at + SIDE, side);
            hit.set(at + LENGTH, length);
        }
        return any && block < 0 ? FAR : best;
    }

    /** How high a building is at a place inside its outline: a sloped roof is the lowest of up to five planes. */
    static float roof(FloatArray blocks, int its, float x, float y) {
        float top = blocks.get(its + 1);
        if (blocks.get(its + City.ROOF) > 0.5f) {
            x -= blocks.get(its + City.FRAME);
            y -= blocks.get(its + City.FRAME + 1);
            float u = TornadoMath.abs(x * blocks.get(its + City.FRAME + 2) + y * blocks.get(its + City.FRAME + 3));
            float v = TornadoMath.abs(y * blocks.get(its + City.FRAME + 2) - x * blocks.get(its + City.FRAME + 3));
            float rise = blocks.get(its + City.RISE);
            float up = TornadoMath.min(rise, blocks.get(its + City.SLOPE) * (blocks.get(its + City.FRAME + 5) - v));
            float ends = blocks.get(its + City.SLOPE + 1);
            if (ends > 0) {
                up = TornadoMath.min(up, ends * (blocks.get(its + City.FRAME + 4) - u));
            }
            top += TornadoMath.max(up, 0) - rise;
        }
        return top;
    }

    /** Where a ray comes under all planes of a sloped roof, or -1. */
    static float meet(FloatArray blocks, int its, float grown, float ox, float oy, float oz, float dx, float dy, float dz) {
        float rx = blocks.get(its + City.FRAME + 2);
        float ry = blocks.get(its + City.FRAME + 3);
        ox -= blocks.get(its + City.FRAME);
        oy -= blocks.get(its + City.FRAME + 1);
        float u = ox * rx + oy * ry;
        float v = oy * rx - ox * ry;
        float du = dx * rx + dy * ry;
        float dv = dy * rx - dx * ry;
        float rise = blocks.get(its + City.RISE) * grown;
        float above = oz - blocks.get(its + 1) * grown + rise; // the eaves
        float slope = blocks.get(its + City.SLOPE) * grown;
        float ends = blocks.get(its + City.SLOPE + 1) * grown;
        float in = -FAR;
        float out = FAR;
        for (int i = 0; i < 5; i++) {
            float far = above - rise;
            float way = dz;
            if (i == 1 || i == 2) {
                float sign = i == 1 ? slope : -slope;
                far = above - slope * blocks.get(its + City.FRAME + 5) + sign * v;
                way = dz + sign * dv;
            } else if (i > 2 && ends > 0) {
                float sign = i == 3 ? ends : -ends;
                far = above - ends * blocks.get(its + City.FRAME + 4) + sign * u;
                way = dz + sign * du;
            }
            if (way < -1e-7f) {
                in = TornadoMath.max(in, -far / way);
            } else if (way > 1e-7f) {
                out = TornadoMath.min(out, -far / way);
            } else if (far > 0) {
                out = -FAR;
            }
        }
        return in < out ? in : -1;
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
        surface(blocks, view, hit, at, x, y, z, t, dx, dy, dz);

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

        float mirror = hit.get(at + MIRROR);
        if (mirror > 0.02f) { // glass: what is seen in it
            float back = 2 * (dx * nx + dy * ny + dz * nz);
            float mx = dx - back * nx;
            float my = dy - back * ny;
            float mz = dz - back * nz;
            far = march(walls, owners, blocks, first, cells, lists, tops, view, hit, second, x, y, z, mx, my, mz, false);
            int block = (int) hit.get(second + BLOCK);
            float lights = TornadoMath.max(hit.get(second + NX) * view.get(SUN) + hit.get(second + NY) * view.get(SUN + 1) + hit.get(second + NZ) * view.get(SUN + 2), 0);
            for (int i = 0; i < 3; i++) {
                float seen;
                if (far >= FAR) {
                    seen = sky(view, i, mx, my, mz);
                } else {
                    float colour = block < 0 ? 0.13f : 0.8f * blocks.get(City.BLOCK * block + 2 + i);
                    seen = colour * (0.6f * lights * view.get(SUNLIGHT + i) + 0.7f * view.get(ZENITH + i));
                }
                hit.set(at + GLOW + i, hit.get(at + GLOW + i) + mirror * seen);
            }
        }
    }
    // end::light[]

    /** Stains and wear: a number between 0 and 1 that changes slowly from place to place. */
    static float worn(float x, float y, int seed) {
        int column = (int) TornadoMath.floor(x);
        int row = (int) TornadoMath.floor(y);
        float u = x - column;
        float v = y - row;
        u = u * u * (3 - 2 * u);
        v = v * v * (3 - 2 * v);
        int its = seed + row * 7307;
        float below = chance(its + column * 1009) * (1 - u) + chance(its + column * 1009 + 1009) * u;
        float above = chance(its + 7307 + column * 1009) * (1 - u) + chance(its + 7307 + column * 1009 + 1009) * u;
        return below * (1 - v) + above * v;
    }

    /** Colour of the spot, what shines there by itself, and how much it mirrors. */
    static void surface(FloatArray blocks, FloatArray view, FloatArray hit, int at, float x, float y, float z, float t, float dx, float dy, float dz) {
        int block = (int) hit.get(at + BLOCK);
        float r = 0.15f;
        float g = 0.155f;
        float b = 0.16f;
        float lit = 0;
        float mirror = 0;
        if (block >= 0) {
            int its = City.BLOCK * block;
            int seed = (int) blocks.get(its + City.SEED) * 131;
            float nz = hit.get(at + NZ);
            float along = hit.get(at + ALONG);
            r = blocks.get(its + 2);
            g = blocks.get(its + 3);
            b = blocks.get(its + 4);
            if (nz > 0.01f) {
                r = blocks.get(its + City.TILES);
                g = blocks.get(its + City.TILES + 1);
                b = blocks.get(its + City.TILES + 2);
                float shade = 0.90f + 0.20f * worn(x * 0.16f, y * 0.16f, seed);
                if (blocks.get(its + City.ROOF) > 0.5f && nz < 0.99f) { // rows of tiles
                    float close = TornadoMath.clamp(1.5f - t / 160, 0, 1);
                    float row = z / 0.28f;
                    int line = (int) TornadoMath.floor(row);
                    int tile = (int) TornadoMath.floor(along / 0.3f + 0.5f * (line & 1));
                    shade *= 1 + close * (0.34f * (row - line) - 0.17f + 0.22f * (chance(seed + line * 577 + tile * 7919) - 0.5f));
                    if (blocks.get(its + City.ROOF) > 2.5f && nz < 0.6f) { // windows in the steep part of a mansard
                        float eaves = blocks.get(its + 1) - blocks.get(its + City.RISE);
                        float u = along / 2.8f - TornadoMath.floor(along / 2.8f);
                        float v = z - eaves;
                        float near = TornadoMath.clamp(1.6f - t / 900, 0, 1);
                        boolean frame = u > 0.27f && u < 0.73f && v > 0.35f && v < 2.35f;
                        boolean window = u > 0.34f && u < 0.66f && v > 0.55f && v < 2.1f;
                        float part = near * (frame ? 1 : 0);
                        r = r * (1 - part) + part * (window ? 0.05f : 0.55f);
                        g = g * (1 - part) + part * (window ? 0.06f : 0.54f);
                        b = b * (1 - part) + part * (window ? 0.07f : 0.50f);
                        mirror = near * (window ? 0.12f : 0);
                        lit = view.get(NIGHT) * near * (window && chance(seed + 31 * (int) TornadoMath.floor(along / 2.8f)) < 0.3f ? 0.9f : 0);
                    }
                }
                r *= shade;
                g *= shade;
                b *= shade;
            } else {
                float length = hit.get(at + LENGTH);
                int facade = (int) blocks.get(its + City.FACADE);
                float base = blocks.get(its);
                float top = blocks.get(its + 1) * grown(blocks, view, its);
                float eaves = blocks.get(its + City.ROOF) > 0.5f ? top - blocks.get(its + City.RISE) : top - 0.7f;
                boolean shops = blocks.get(its + City.SHOP) > 0.5f && z < 4;
                float near = TornadoMath.clamp(1.6f - t / 900, 0, 1); // far away, a window is smaller than a dot
                float close = TornadoMath.clamp(1.5f - t / 110, 0, 1);

                // the window: how wide its part of the wall is, and where in it the glass begins and ends
                float wide = 2.5f + 1.1f * chance(seed + 1);
                float tall = 3.1f + 0.4f * chance(seed + 2);
                float left = 0.29f;
                float low = 0.27f;
                float high = 0.79f;
                float deep = 0.22f;
                float glass = 0.24f; // of the wall, for far away
                if (facade == Looks.STONE) {
                    wide = 2.3f + 0.6f * chance(seed + 1);
                    left = 0.28f;
                    low = 0.12f;
                    high = 0.80f;
                    deep = 0.32f;
                    glass = 0.28f;
                } else if (facade == Looks.CONCRETE) {
                    boolean bands = chance(seed + 3) < 0.5f;
                    wide = bands ? 1.7f : 3.4f;
                    left = bands ? 0.025f : 0.14f;
                    low = 0.32f;
                    high = 0.84f;
                    deep = 0.18f;
                    glass = 0.42f;
                } else if (facade == Looks.GLASS) {
                    wide = 1.5f + 0.5f * chance(seed + 1);
                    tall = 3.8f;
                    left = 0.03f;
                    low = 0.16f;
                    high = 0.985f;
                    deep = 0.05f;
                    glass = 0.78f;
                } else if (facade == Looks.METAL) {
                    wide = 6;
                    tall = 6.5f;
                    left = 0.22f;
                    low = 0.62f;
                    high = 0.80f;
                    deep = 0.05f;
                    glass = 0.08f;
                }
                if (shops) {
                    wide = 4.4f;
                    tall = 4;
                    left = 0.05f;
                    low = 0.08f;
                    high = 0.76f;
                    deep = 0.35f;
                    glass = 0.55f;
                }
                int columns = TornadoMath.max((int) (length / wide), 1);
                wide = length / columns;
                float across = along / wide;
                float level = (z - base) / tall;
                int column = (int) TornadoMath.floor(across);
                int floor = (int) TornadoMath.floor(level);
                float u = across - column;
                float v = level - floor;
                boolean room = facade != Looks.BLANK && wide > 1.2f && (floor + high) * tall + base < eaves;
                boolean open = room && u > left && u < 1 - left && v > low && v < high;

                // wear, brick, floors and edges
                float shade = 0.88f + 0.24f * worn(along * 0.22f, z * 0.16f, seed + 77);
                shade *= 0.90f + 0.10f * TornadoMath.clamp(z / 2.5f, 0, 1); // dirt from the street
                if (facade == Looks.BRICK && !shops) {
                    float row = z / 0.085f;
                    int line = (int) TornadoMath.floor(row);
                    float brick = along / 0.25f + 0.5f * (line & 1);
                    int one = (int) TornadoMath.floor(brick);
                    boolean mortar = row - line < 0.14f || brick - one < 0.05f;
                    shade *= 1 + close * (mortar ? 0.35f : 0.30f * (chance(seed + line * 577 + one * 7919) - 0.5f));
                } else if (facade == Looks.METAL) {
                    float rib = along / 0.4f - TornadoMath.floor(along / 0.4f);
                    shade *= 1 + close * (rib < 0.3f ? -0.18f : 0.05f);
                }
                if (facade == Looks.STONE || facade == Looks.PLASTER && chance(seed + 4) < 0.4f) {
                    shade *= v < 0.05f && level > 0.9f ? 1 + 0.22f * near : v > 0.96f && level > 0.9f ? 1 - 0.25f * near : 1; // a ledge, and its shadow
                }
                if (z > eaves - 0.45f && facade != Looks.GLASS && facade != Looks.BLANK) {
                    shade *= 1 + 0.16f * near;
                }
                r *= shade;
                g *= shade;
                b *= shade;

                float straight = TornadoMath.max(TornadoMath.abs(dx * hit.get(at + NX) + dy * hit.get(at + NY)), 0.05f);
                float shine = 1 - TornadoMath.min(straight, 1);
                shine = 0.05f + 0.95f * shine * shine * shine * shine * shine;
                float dark = 0.05f;
                if (facade == Looks.GLASS && !shops) {
                    shine = 0.30f + 0.70f * shine;
                }
                if (open) {
                    // the glass lies deeper than the wall: seen from the side, there is less of it
                    float side = hit.get(at + SIDE);
                    float ex = -side * hit.get(at + NY);
                    float ey = side * hit.get(at + NX);
                    float gu = u + deep * (dx * ex + dy * ey) / straight / wide;
                    float gv = v + deep * dz / straight / tall;
                    boolean seen = gu > left && gu < 1 - left && gv > low && gv < high;
                    if (seen) {
                        float edgeU = TornadoMath.min(gu - left, 1 - left - gu) * wide;
                        float edgeV = TornadoMath.min(gv - low, high - gv) * tall;
                        float middle = TornadoMath.abs(gu - 0.5f) * wide;
                        boolean bars = facade < Looks.CONCRETE && !shops && (TornadoMath.min(edgeU, edgeV) < 0.07f || middle < 0.035f);
                        float curtain = chance(seed + floor * 104729 + column * 1299709 + 5);
                        float behind = curtain < 0.30f && facade < Looks.GLASS && !shops && gv > high - (high - low) * (0.3f + 2 * curtain) ? 0.34f : dark;
                        // the upper edge throws a shadow on the glass
                        float facing = hit.get(at + NX) * view.get(SUN) + hit.get(at + NY) * view.get(SUN + 1);
                        float shadow = facing > 0.02f && view.get(SUN + 2) > 0 && gv + deep * view.get(SUN + 2) / facing / tall > high ? 0.45f : 1;
                        float part = bars ? 0.55f * shadow : behind * shadow;
                        r = r * (1 - near) + near * (facade == Looks.GLASS && !shops ? 0.6f * r : part);
                        g = g * (1 - near) + near * (facade == Looks.GLASS && !shops ? 0.6f * g : part * 1.02f);
                        b = b * (1 - near) + near * (facade == Looks.GLASS && !shops ? 0.6f * b : part * 1.03f);
                        mirror = near * (bars ? 0 : shine);
                        boolean home = chance(seed + floor * 104729 + column * 1299709) < (shops ? 0.7f : 0.34f);
                        lit = view.get(NIGHT) * near * (home && !bars ? 0.55f + 0.6f * chance(seed + floor * 31 + column * 7) : 0);
                    } else {
                        r *= 1 - 0.35f * near; // the side of the opening
                        g *= 1 - 0.35f * near;
                        b *= 1 - 0.35f * near;
                    }
                } else if (shops && v >= high && near > 0) { // the sign above
                    float sign = chance(seed + column * 7919 + 9);
                    r = r * (1 - near) + near * (0.07f + 0.30f * sign * sign);
                    g = g * (1 - near) + near * (0.07f + 0.13f * chance(seed + column * 7919 + 10));
                    b = b * (1 - near) + near * (0.07f + 0.17f * chance(seed + column * 7919 + 11));
                } else if (room && facade == Looks.PLASTER && floor > 0 && chance(seed + 6) < 0.45f && v < 0.36f && u > 0.12f && u < 0.88f) { // a balcony
                    float bar = along / 0.14f - TornadoMath.floor(along / 0.14f);
                    float iron = v < 0.05f ? 0.75f : v > 0.33f ? 0.35f : 1 - close * (bar < 0.3f ? 0.6f : 0) - (1 - close) * 0.18f;
                    r *= 1 - near + near * iron;
                    g *= 1 - near + near * iron;
                    b *= 1 - near + near * iron;
                }
                if (facade != Looks.BLANK) { // far away: all of it together
                    float part = (1 - near) * glass;
                    float inside = facade == Looks.GLASS ? 0.6f : 0.12f;
                    r *= 1 - part * (1 - inside);
                    g *= 1 - part * (1 - inside);
                    b *= 1 - part * (1 - inside);
                    mirror += part * shine;
                    float some = chance(seed + (floor >> 1) * 7307 + (column >> 2) * 15731);
                    lit += view.get(NIGHT) * (1 - near) * (some < 0.18f ? 0.30f : some < 0.5f ? 0.06f : 0.004f);
                }
            }
            if (view.get(GUESSES) > 0.5f) {
                float source = blocks.get(its + 5);
                float grey = (r + g + b) / 3;
                r = grey * (source > 1.5f ? 1.25f : source > 0.5f ? 1.15f : 0.55f);
                g = grey * (source > 1.5f ? 0.50f : source > 0.5f ? 0.95f : 0.85f);
                b = grey * (source > 1.5f ? 0.30f : source > 0.5f ? 0.35f : 1.20f);
                mirror *= 0.3f;
            }
        }
        hit.set(at + COLOUR, r);
        hit.set(at + COLOUR + 1, g);
        hit.set(at + COLOUR + 2, b);
        hit.set(at + GLOW, 1.05f * lit);
        hit.set(at + GLOW + 1, 0.64f * lit);
        hit.set(at + GLOW + 2, 0.25f * lit);
        hit.set(at + MIRROR, mirror);
    }
}
