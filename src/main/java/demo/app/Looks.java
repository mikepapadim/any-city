package demo.app;

import java.util.Locale;
import java.util.Map;

/**
 * What a building looks like. The map says so for a few; for all others this makes it up, from the part of the world, the use, the height and the
 * outline, always the same for the same building.
 */
final class Looks {

    // facades
    static final int PLASTER = 0;
    static final int BRICK = 1;
    static final int STONE = 2;
    static final int CONCRETE = 3;
    static final int GLASS = 4;
    static final int METAL = 5;
    static final int BLANK = 6; // no windows

    // roofs
    static final int FLAT = 0;
    static final int GABLED = 1;
    static final int HIPPED = 2;
    static final int MANSARD = 3;

    /**
     * @param pitched
     *     how many of the low buildings have a sloped roof, 0 to 1
     * @param slope
     *     metres up for each metre in
     * @param many
     *     how often there is plaster, brick, stone, concrete
     */
    private record Region(float pitched, float slope, boolean mansards, float[] many, float[][] plaster, float[][] roofs) {
    }

    private static final float[][] BRICKS = {{.33f, .15f, .10f}, {.39f, .20f, .13f}, {.27f, .13f, .10f}, {.42f, .29f, .19f}, {.36f, .24f, .17f}};
    private static final float[][] STONES = {{.56f, .50f, .40f}, {.61f, .55f, .45f}, {.50f, .46f, .39f}, {.44f, .41f, .37f}};
    private static final float[][] CONCRETES = {{.46f, .45f, .43f}, {.55f, .54f, .51f}, {.38f, .38f, .37f}, {.60f, .57f, .52f}};
    private static final float[][] GLASSES = {{.10f, .14f, .17f}, {.13f, .16f, .17f}, {.08f, .11f, .15f}, {.16f, .16f, .15f}};
    private static final float[][] METALS = {{.48f, .50f, .51f}, {.36f, .41f, .45f}, {.55f, .54f, .50f}};
    private static final float[][] SLATE = {{.13f, .14f, .16f}, {.17f, .17f, .18f}, {.20f, .19f, .18f}};
    private static final float[][] ZINC = {{.30f, .33f, .36f}, {.26f, .28f, .31f}, {.34f, .36f, .38f}};
    private static final float[][] TILES = {{.42f, .17f, .10f}, {.36f, .15f, .10f}, {.47f, .22f, .13f}, {.29f, .14f, .11f}};
    private static final float[][] TERRACOTTA = {{.50f, .27f, .16f}, {.55f, .32f, .20f}, {.44f, .23f, .15f}};
    private static final float[][] SHINGLES = {{.19f, .18f, .17f}, {.25f, .21f, .18f}, {.15f, .15f, .16f}};
    private static final float[][] PASTEL = {{.66f, .60f, .47f}, {.70f, .67f, .60f}, {.62f, .50f, .36f}, {.60f, .60f, .55f}, {.64f, .52f, .44f}, {.55f, .57f, .50f}};
    private static final float[][] OCHRE = {{.66f, .52f, .35f}, {.68f, .60f, .47f}, {.60f, .41f, .28f}, {.70f, .66f, .57f}, {.62f, .46f, .36f}};
    private static final float[][] WHITE = {{.72f, .70f, .65f}, {.66f, .62f, .54f}, {.70f, .65f, .55f}, {.60f, .57f, .51f}, {.67f, .57f, .46f}};

    private static final Region BRITISH = new Region(.9f, .75f, false, new float[] {.15f, .62f, .18f, .05f}, PASTEL, SLATE);
    private static final Region FRENCH = new Region(.85f, .8f, true, new float[] {.25f, .07f, .63f, .05f}, WHITE, ZINC);
    private static final Region LOWLANDS = new Region(.8f, .85f, false, new float[] {.25f, .60f, .07f, .08f}, PASTEL, TILES);
    private static final Region CENTRAL = new Region(.88f, .85f, false, new float[] {.74f, .06f, .10f, .10f}, PASTEL, TILES);
    private static final Region SOUTHERN = new Region(.6f, .38f, false, new float[] {.68f, .10f, .16f, .06f}, OCHRE, TERRACOTTA);
    private static final Region AEGEAN = new Region(.18f, .38f, false, new float[] {.80f, .02f, .08f, .10f}, WHITE, TERRACOTTA);
    private static final Region AMERICAN = new Region(.6f, .6f, false, new float[] {.14f, .46f, .22f, .18f}, PASTEL, SHINGLES);
    private static final Region EASTERN = new Region(.45f, .5f, false, new float[] {.45f, .08f, .05f, .42f}, WHITE, SLATE);
    private static final Region OTHER = new Region(.15f, .45f, false, new float[] {.62f, .10f, .08f, .20f}, OCHRE, TERRACOTTA);

    private static final Map<String, Integer> FACADES = Map.of("plaster", PLASTER, "brick", BRICK, "stone", STONE, "concrete", CONCRETE, "cement_block", CONCRETE, "glass", GLASS, "metal", METAL, "wood", PLASTER, "timber_framing",
            PLASTER);
    private static final Map<String, Integer> ROOFS = Map.ofEntries(Map.entry("flat", FLAT), Map.entry("skillion", FLAT), Map.entry("sawtooth", FLAT), Map.entry("gabled", GABLED), Map.entry("saltbox", GABLED), Map.entry("round", GABLED),
            Map.entry("half_hipped", GABLED), Map.entry("hipped", HIPPED), Map.entry("pyramidal", HIPPED), Map.entry("dome", HIPPED), Map.entry("onion", HIPPED), Map.entry("mansard", MANSARD), Map.entry("gambrel", MANSARD));

    private final Region region;

    Looks(double lon, double lat) {
        region = lon > -11 && lon < 2 && lat > 50 && lat < 61 ? BRITISH
                : lon > -5 && lon < 7.4 && lat > 45.4 && lat < 50.7 ? FRENCH
                : lon > 2 && lon < 10.6 && lat > 50.6 && lat < 58 ? LOWLANDS
                : lon > 5 && lon < 45 && lat > 45.6 ? CENTRAL
                : lon > 19 && lon < 37 && lat > 29 && lat < 41.6 ? AEGEAN
                : lon > -11 && lon < 30 && lat > 35.5 && lat < 46 ? SOUTHERN
                : lon > -170 && lon < -50 && lat > 24 ? AMERICAN
                : lon > 100 && lon < 150 && lat > 20 ? EASTERN : OTHER;
    }

    /** The smallest box around an outline that is turned like one of its walls: middle, direction of the long side, half its length, half its width. */
    record Frame(float x, float y, float ax, float ay, float length, float width, float full) {

        Frame turned() {
            return new Frame(x, y, -ay, ax, width, length, full);
        }

        static Frame of(float[] w) {
            Frame best = null;
            float least = Float.MAX_VALUE;
            float tried = 0;
            for (int pass = 0; pass < 6; pass++) { // the longest walls are enough
                float longest = 0;
                int wall = 0;
                for (int i = 0; i < w.length; i += 4) {
                    float length = (w[i + 2] - w[i]) * (w[i + 2] - w[i]) + (w[i + 3] - w[i + 1]) * (w[i + 3] - w[i + 1]);
                    if (length > longest && (pass == 0 || length < tried)) {
                        longest = length;
                        wall = i;
                    }
                }
                if (longest == 0) {
                    break;
                }
                tried = longest;
                float length = (float) Math.sqrt(longest);
                float ax = (w[wall + 2] - w[wall]) / length;
                float ay = (w[wall + 3] - w[wall + 1]) / length;
                float u0 = Float.MAX_VALUE;
                float u1 = -Float.MAX_VALUE;
                float v0 = Float.MAX_VALUE;
                float v1 = -Float.MAX_VALUE;
                for (int i = 0; i < w.length; i += 4) {
                    float u = w[i] * ax + w[i + 1] * ay;
                    float v = -w[i] * ay + w[i + 1] * ax;
                    u0 = Math.min(u0, u);
                    u1 = Math.max(u1, u);
                    v0 = Math.min(v0, v);
                    v1 = Math.max(v1, v);
                }
                float size = (u1 - u0) * (v1 - v0);
                if (size < least) {
                    least = size;
                    float u = (u0 + u1) / 2;
                    float v = (v0 + v1) / 2;
                    best = new Frame(u * ax - v * ay, u * ay + v * ax, ax, ay, (u1 - u0) / 2, (v1 - v0) / 2, Shapes.area(w) / Math.max(size, 0.01f));
                }
            }
            return best == null || best.length >= best.width ? best : best.turned();
        }
    }

    /** Numbers that look random, but belong to the building. */
    static int seed(float[] w) {
        int seed = Float.floatToIntBits(w[0]) * 31 + Float.floatToIntBits(w[1]);
        seed = (seed ^ seed >>> 15) * 0x2c1b3c6d;
        seed = (seed ^ seed >>> 12) * 0x297a2d39;
        return seed ^ seed >>> 16;
    }

    static float chance(int seed, int which) {
        return Rays.chance(seed + 7919 * which);
    }

    int facade(Building b, float height, int seed) {
        Integer mapped = b.facade() == null ? null : FACADES.get(b.facade());
        if (mapped != null) {
            return mapped;
        }
        String use = b.use() == null ? "" : b.use();
        float luck = chance(seed, 1);
        if (use.equals("church") || use.equals("cathedral") || use.equals("chapel")) {
            return region == BRITISH || region == FRENCH || luck < .5f ? STONE : region == LOWLANDS ? BRICK : PLASTER;
        }
        if (use.equals("industrial") || use.equals("warehouse") || use.equals("hangar")) {
            return luck < .6f ? METAL : luck < .8f ? BRICK : CONCRETE;
        }
        if (height > 60) {
            return luck < .5f ? GLASS : luck < .75f ? CONCRETE : region == AMERICAN ? luck < .9f ? STONE : BRICK : CONCRETE;
        }
        boolean work = use.equals("office") || use.equals("commercial") || use.equals("retail") || "commercial".equals(b.kind());
        if (work && height > 14 && luck < .55f) {
            return luck < .25f ? GLASS : CONCRETE;
        }
        luck = chance(seed, 2);
        int facade = 0;
        while (facade < 3 && luck > region.many[facade]) {
            luck -= region.many[facade++];
        }
        return facade;
    }

    float[] colour(Building b, int facade, int seed) {
        float[] mapped = colour(b.colour());
        if (mapped != null) {
            return mapped;
        }
        float[][] all = switch (facade) {
            case BRICK -> BRICKS;
            case STONE -> STONES;
            case CONCRETE, BLANK -> CONCRETES;
            case GLASS -> GLASSES;
            case METAL -> METALS;
            default -> region.plaster;
        };
        return vary(all[(int) (chance(seed, 3) * all.length)], seed);
    }

    float[] roofColour(Building b, int roof, int seed) {
        float[] mapped = colour(b.roofColour());
        if (mapped != null) {
            return mapped;
        }
        if (roof == FLAT) {
            float grey = .22f + .26f * chance(seed, 4);
            return new float[] {grey, grey * .98f, grey * .94f};
        }
        return vary(region.roofs[(int) (chance(seed, 4) * region.roofs.length)], seed);
    }

    private static float[] vary(float[] colour, int seed) {
        float light = .88f + .24f * chance(seed, 5);
        return new float[] {colour[0] * light, colour[1] * light, colour[2] * light};
    }

    /** @param frame null for an outline that has none */
    int roof(Building b, Frame frame, float height, int seed) {
        if (frame == null || b.role() == Building.PART || b.base() > 0 || frame.full < .8f || frame.width < 1.8f || frame.width > 11 || height < 2.8f) {
            return FLAT;
        }
        Integer mapped = b.roof() == null ? null : ROOFS.get(b.roof());
        if (mapped != null) {
            return mapped;
        }
        String use = b.use() == null ? "" : b.use();
        boolean plain = use.equals("industrial") || use.equals("warehouse") || use.equals("garages") || use.equals("retail") || use.equals("roof") || use.equals("office") || use.equals("carport");
        float luck = chance(seed, 6);
        float share = region.pitched * (height > 26 ? 0 : height > 18 && !region.mansards ? .7f : 1) * (plain ? .25f : 1) * (region == AMERICAN && height > 10 ? .12f : 1);
        if (luck > share) {
            return FLAT;
        }
        if (region.mansards && height > 11) {
            return MANSARD;
        }
        return chance(seed, 7) < (region == SOUTHERN || region == AEGEAN ? .6f : .28f) ? HIPPED : GABLED;
    }

    /** How high the sloped part is. */
    float rise(int roof, Frame frame, float height, int seed) {
        if (roof == MANSARD) {
            return Math.min(3.4f, height * .3f);
        }
        return Math.min(Math.min(frame.width * region.slope * (.85f + .3f * chance(seed, 8)), 6.5f), height * .48f);
    }

    /** Shops at the street. */
    boolean shop(Building b, float height, int seed) {
        String use = b.use() == null ? "" : b.use();
        return use.equals("retail") || use.equals("commercial") || use.equals("supermarket") || height > 10 && !use.equals("church") && !use.equals("school") && !use.equals("hospital") && chance(seed, 9) < .45f;
    }

    private static final Map<String, String> NAMES = Map.ofEntries(Map.entry("white", "#f0f0ec"), Map.entry("black", "#222222"), Map.entry("grey", "#808080"), Map.entry("gray", "#808080"), Map.entry("red", "#a03a2c"), Map.entry("brown", "#7a5238"),
            Map.entry("beige", "#dccfae"), Map.entry("yellow", "#d9b95a"), Map.entry("green", "#5d7a58"), Map.entry("blue", "#5a7595"), Map.entry("orange", "#c47a43"), Map.entry("silver", "#b8bcc0"), Map.entry("tan", "#c8ac84"));

    /** @return how much of red, green and blue it throws back, or null for something that is no colour */
    static float[] colour(String text) {
        if (text == null) {
            return null;
        }
        String hex = NAMES.getOrDefault(text.toLowerCase(Locale.ROOT), text);
        if (hex.matches("#[0-9a-fA-F]{3}")) {
            hex = "#" + hex.charAt(1) + hex.charAt(1) + hex.charAt(2) + hex.charAt(2) + hex.charAt(3) + hex.charAt(3);
        }
        if (!hex.matches("#[0-9a-fA-F]{6}")) {
            return null;
        }
        var out = new float[3];
        for (int i = 0; i < 3; i++) {
            float part = Integer.parseInt(hex.substring(1 + 2 * i, 3 + 2 * i), 16) / 255f;
            out[i] = Math.clamp((float) Math.pow(part, 2.2), .02f, .75f); // paint is never as white as a screen
        }
        return out;
    }
}
