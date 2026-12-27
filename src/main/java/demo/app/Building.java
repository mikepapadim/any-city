package demo.app;

/**
 * One building, in metres from the middle of the city, x to the east and y to the north.
 *
 * @param walls
 *     x and y of both ends, for each wall, courtyards included
 * @param height
 *     as mapped, or NaN
 * @param base
 *     where it begins, above the ground
 * @param floors
 *     as mapped, or 0
 */
record Building(float[] walls, float height, float base, int floors, String kind, String use) {
}
