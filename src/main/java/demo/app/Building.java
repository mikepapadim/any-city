package demo.app;

/**
 * One building, or a part of one, in metres from the middle of the city, x to the east and y to the north.
 *
 * @param walls
 *     x and y of both ends, for each wall, courtyards included
 * @param height
 *     as mapped, or NaN
 * @param base
 *     where it begins, above the ground
 * @param floors
 *     as mapped, or 0
 * @param roof
 *     its shape as mapped, or null; so are the material of the facade, and the colours of the facade and of the roof
 * @param role
 *     {@link #WHOLE}, {@link #OUTLINE} or {@link #PART}
 */
record Building(float[] walls, float height, float base, int floors, String kind, String use, int role, String roof, String facade, String colour, String roofColour) {

    Building(float[] walls, float height, float base, int floors, String kind, String use, int role) {
        this(walls, height, base, floors, kind, use, role, null, null, null, null);
    }

    static final int WHOLE = 0;
    static final int OUTLINE = 1; // its parts are mapped too, and show it better
    static final int PART = 2;
}
