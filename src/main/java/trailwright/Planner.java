package trailwright;

import java.util.*;

/** Turns the clicked points into the exact blocks to place. Has no Minecraft imports, so it can be tested alone. */
public final class Planner {
    public static final int MAX_LENGTH = 300, MAX_POINTS = 40;
    private static final double STEP = 0.25;

    public record Pos(int x, int y, int z) {}
    public enum Kind { AIR, PLANT, LEAVES, LOG, SOIL, GROUND, WATER, OTHER }
    public interface Terrain { Kind at(int x, int y, int z); }

    public static final class Node {
        int x, y, z;
        double bend = 0.5;
        Node(int x, int y, int z) { this.x = x; this.y = y; this.z = z; }
    }

    public static final class Plan {
        final Map<Pos, String> blocks = new LinkedHashMap<>();
        final Set<Pos> blocked = new LinkedHashSet<>();
        final List<Sample> line = new ArrayList<>();
    }

    static final class Sample {
        double x, z, ref, s, top;
        final int segment;
        boolean wet, gap, onBridge;
        Settings.Bridge bridge;
        Sample(double x, double z, double ref, int segment) { this.x = x; this.z = z; this.ref = ref; this.segment = segment; }
    }

    // ---- what each block counts as ----

    private static final Set<String> SOIL = Set.of("grass_block", "dirt", "coarse_dirt", "rooted_dirt", "podzol", "mycelium", "moss_block", "pale_moss_block", "mud", "muddy_mangrove_roots");
    private static final Set<String> GROUND = Set.of("sand", "red_sand", "gravel", "stone", "andesite", "diorite", "granite", "deepslate", "tuff", "calcite", "sandstone", "red_sandstone",
            "terracotta", "snow_block", "powder_snow", "clay", "ice", "packed_ice", "blue_ice", "dirt_path", "basalt", "smooth_basalt", "dripstone_block",
            "cinnabar", "sulfur");
    private static final Set<String> MODDED_GROUND = Set.of("white_sand", "orange_sand", "black_sand", "mossy_black_sand", "white_sandstone", "orange_sandstone", "black_sandstone",
            "dried_salt", "flesh", "porous_flesh", "brimstone");
    private static final Set<String> PLANTS = Set.of("cactus", "bamboo", "pumpkin", "melon", "azalea", "flowering_azalea", "snow", "moss_carpet", "pale_moss_carpet", "leaf_litter",
            "big_dripleaf", "sweet_berry_bush", "cocoa", "lily_pad");
    private static final String[] MAN_MADE = {"torch", "redstone", "rail", "button", "lever", "pressure_plate", "tripwire", "sign", "banner", "skull", "head", "repeater",
            "comparator", "wire", "ladder", "wheat", "carrots", "potatoes", "beetroots", "melon_stem", "pumpkin_stem", "_crop", "nether_wart", "portal"};

    public static Kind classify(String id, boolean collides, boolean fluid, boolean blockEntity, boolean persistentLeaves) {
        int colon = id.indexOf(':');
        String ns = id.substring(0, colon), n = id.substring(colon + 1);
        boolean vanilla = ns.equals("minecraft");
        if (vanilla && (n.equals("air") || n.equals("cave_air") || n.equals("void_air"))) return Kind.AIR;
        if (blockEntity) return Kind.OTHER;
        if (n.equals("water") || n.contains("kelp") || n.endsWith("seagrass")) return Kind.WATER;
        if (n.equals("lava")) return Kind.OTHER;
        if (n.endsWith("_leaves")) return persistentLeaves ? Kind.OTHER : Kind.LEAVES;
        if (!n.startsWith("stripped_") && (n.endsWith("_log") || n.endsWith("_wood")) || n.endsWith("mushroom_block") || n.endsWith("mushroom_stem") || n.equals("flower_stem")) return Kind.LOG;
        if (vanilla ? SOIL.contains(n) : n.endsWith("grass_block") || n.endsWith("dirt")) return Kind.SOIL;
        if (vanilla ? GROUND.contains(n) || n.endsWith("_terracotta") && !n.endsWith("glazed_terracotta") || n.endsWith("_ore") : MODDED_GROUND.contains(n)) return Kind.GROUND;
        if (n.equals("fire") || n.equals("soul_fire")) return Kind.OTHER;
        for (String word : MAN_MADE) if (n.contains(word)) return Kind.OTHER;
        if (PLANTS.contains(n) || !collides && !fluid) return Kind.PLANT;
        return Kind.OTHER;
    }

    // ---- planning ----

    public static Plan plan(List<Node> nodes, Settings st, Terrain t) {
        Plan plan = new Plan();
        if (nodes.size() < 2) return plan;
        List<Sample> line = spline(nodes, st);
        measure(line);
        if (st.curve == Settings.Curve.WINDING) {
            double len = line.get(line.size() - 1).s;
            double[] off = new double[line.size()];
            for (int i = 0; i < off.length; i++) {
                double s = line.get(i).s;
                off[i] = 1.8 * Math.sin(s / 4.0 + st.seed % 7) * Math.min(1, Math.min(s, len - s) / 6);
            }
            shift(line, off);
        }
        if (st.avoid) detour(line, st, t);
        profile(line, st, t);
        plan.line.addAll(line);
        rasterise(plan, st, t);
        connectFences(plan);
        return plan;
    }

    static double length(List<Node> nodes) {
        double sum = 0;
        for (int i = 1; i < nodes.size(); i++) sum += Math.hypot(nodes.get(i).x - nodes.get(i - 1).x, nodes.get(i).z - nodes.get(i - 1).z);
        return sum;
    }

    private static List<Sample> spline(List<Node> p, Settings st) {
        List<Sample> out = new ArrayList<>();
        int n = p.size();
        for (int i = 0; i < n - 1; i++) {
            Node a = p.get(i), b = p.get(i + 1);
            double p0x = i > 0 ? p.get(i - 1).x : 2 * a.x - b.x, p0z = i > 0 ? p.get(i - 1).z : 2 * a.z - b.z;
            double p3x = i < n - 2 ? p.get(i + 2).x : 2 * b.x - a.x, p3z = i < n - 2 ? p.get(i + 2).z : 2 * b.z - a.z;
            double k1 = a.bend * st.curve.factor, k2 = b.bend * st.curve.factor;
            int steps = Math.max(1, (int) Math.ceil(Math.hypot(b.x - a.x, b.z - a.z) * 1.2 / STEP));
            for (int k = i == 0 ? 0 : 1; k <= steps; k++) {
                double u = (double) k / steps, u2 = u * u, u3 = u2 * u;
                double h1 = 2 * u3 - 3 * u2 + 1, h2 = u3 - 2 * u2 + u, h3 = -2 * u3 + 3 * u2, h4 = u3 - u2;
                // straight lines need their own tangents, otherwise points bunch up
                boolean flat = k1 == 0 && k2 == 0;
                double x = flat ? a.x + (b.x - a.x) * u : h1 * a.x + h2 * k1 * (b.x - p0x) + h3 * b.x + h4 * k2 * (p3x - a.x);
                double z = flat ? a.z + (b.z - a.z) * u : h1 * a.z + h2 * k1 * (b.z - p0z) + h3 * b.z + h4 * k2 * (p3z - a.z);
                out.add(new Sample(x + 0.5, z + 0.5, (a.y + 1) * (1 - u) + (b.y + 1) * u, i));
            }
        }
        return out;
    }

    private static void measure(List<Sample> line) {
        for (int i = 1; i < line.size(); i++) {
            Sample a = line.get(i - 1), b = line.get(i);
            b.s = a.s + Math.hypot(b.x - a.x, b.z - a.z);
        }
    }

    /** Unit vector pointing sideways from the line at sample i. */
    private static double[] normal(List<Sample> line, int i) {
        Sample a = line.get(Math.max(0, i - 2)), b = line.get(Math.min(line.size() - 1, i + 2));
        double dx = b.x - a.x, dz = b.z - a.z, len = Math.hypot(dx, dz);
        return len < 1e-6 ? new double[]{0, 0} : new double[]{-dz / len, dx / len};
    }

    private static void shift(List<Sample> line, double[] off) {
        double[][] normals = new double[line.size()][];
        for (int i = 0; i < normals.length; i++) normals[i] = normal(line, i);
        for (int i = 0; i < normals.length; i++) {
            line.get(i).x += normals[i][0] * off[i];
            line.get(i).z += normals[i][1] * off[i];
        }
        measure(line);
    }

    /** Highest floor block close to the expected height, looking through trees and plants. */
    static int surface(Terrain t, int x, int z, int expected) {
        int y = expected + 4;
        while (y < expected + 16 && solid(t.at(x, y, z))) y++;
        while (y > expected - 32 && !solid(t.at(x, y, z)) && t.at(x, y, z) != Kind.WATER) y--;
        return y;
    }

    private static boolean solid(Kind k) { return k == Kind.SOIL || k == Kind.GROUND || k == Kind.OTHER; }

    private static void detour(List<Sample> line, Settings st, Terrain t) {
        int n = line.size(), half = st.width / 2;
        double len = line.get(n - 1).s;
        double[] raw = new double[n], spread = new double[n], smooth = new double[n];
        for (int i = 0; i < n; i += 4) {
            Sample p = line.get(i);
            if (p.s < 2 || p.s > len - 2) continue;
            double[] side = normal(line, i);
            for (int tries = 0; tries <= 12; tries++) {
                int off = tries % 2 == 1 ? (tries + 1) / 2 : -tries / 2;
                if (!obstructed(t, p.x + side[0] * off, p.z + side[1] * off, p.ref, half, side)) {
                    for (int j = i; j < Math.min(n, i + 4); j++) raw[j] = off;
                    break;
                }
            }
        }
        for (int i = 0; i < n; i++)
            for (int j = Math.max(0, i - 12); j <= Math.min(n - 1, i + 12); j++)
                if (Math.abs(raw[j]) > Math.abs(spread[i])) spread[i] = raw[j];
        for (int i = 0; i < n; i++) {
            double sum = 0;
            int count = 0;
            for (int j = Math.max(0, i - 8); j <= Math.min(n - 1, i + 8); j++, count++) sum += spread[j];
            double s = line.get(i).s;
            smooth[i] = sum / count * Math.max(0, Math.min(1, Math.min(s, len - s) / 3));
        }
        shift(line, smooth);
    }

    private static boolean obstructed(Terrain t, double cx, double cz, double ref, int half, double[] side) {
        for (int w = -half; w <= half; w++) {
            int x = (int) Math.floor(cx + side[0] * w), z = (int) Math.floor(cz + side[1] * w);
            int y = surface(t, x, z, (int) Math.round(ref) - 1);
            if (y + 1 > ref + 4 || t.at(x, y, z) == Kind.OTHER) return true;
            for (int up = 1; up <= 3; up++) {
                Kind k = t.at(x, y + up, z);
                if (k == Kind.LOG || k == Kind.OTHER) return true;
            }
        }
        return false;
    }

    /** Works out the walking height along the line and where bridges are needed. */
    private static void profile(List<Sample> line, Settings st, Terrain t) {
        int n = line.size();
        double[] ground = new double[n];
        for (int i = 0; i < n; i++) {
            Sample p = line.get(i);
            int x = (int) Math.floor(p.x), z = (int) Math.floor(p.z);
            int y = surface(t, x, z, (int) Math.round(p.ref) - 1);
            ground[i] = y + 1;
            p.wet = t.at(x, y, z) == Kind.WATER;
            p.onBridge = p.wet;
        }
        for (int i = 0; i + 1 < n; i++) { // cliff edges: a sharp drop that comes back up
            if (line.get(i).onBridge || ground[i + 1] > ground[i] - 1.5) continue;
            double low = ground[i + 1];
            for (int j = i + 2; j < Math.min(n, i + 200); j++) {
                low = Math.min(low, ground[j]);
                if (!line.get(j).wet && ground[j] >= ground[i] - 2) {
                    if (low <= ground[i] - 4) for (int k = i + 1; k < j; k++) { line.get(k).onBridge = true; line.get(k).gap = true; }
                    break;
                }
            }
        }
        double[] h = ground.clone();
        for (int a = 0; a < n; a++) {
            if (!line.get(a).onBridge) continue;
            int b = a;
            double water = -1000;
            boolean gap = false;
            while (true) {
                Sample p = line.get(b);
                if (p.wet) water = Math.max(water, ground[b]);
                gap |= p.gap;
                if (b + 1 >= n || !line.get(b + 1).onBridge) break;
                b++;
            }
            double from = a > 0 ? ground[a - 1] : b + 1 < n ? ground[b + 1] : ground[a];
            double to = b + 1 < n ? ground[b + 1] : from;
            double span = line.get(b).s - line.get(a).s + 1;
            Settings.Bridge type = resolve(st.bridge, gap, span);
            for (int i = a; i <= b; i++) {
                double u = (i - a + 1.0) / (b - a + 2.0);
                double deck = from + (to - from) * u;
                if (type == Settings.Bridge.STEPPING) deck = water;
                else {
                    if (water > -1000) deck = Math.max(deck, water + 0.5);
                    if (type == Settings.Bridge.ARCHED) deck += Math.min(3, span / 5) * Math.sin(Math.PI * u);
                }
                h[i] = deck;
                line.get(i).bridge = type;
            }
            a = b;
        }
        double[] smooth = h.clone();
        for (int i = 0; i < n; i++) {
            if (line.get(i).onBridge) continue;
            double sum = 0;
            int count = 0;
            for (int j = Math.max(0, i - 10); j <= Math.min(n - 1, i + 10); j++, count++) sum += h[j];
            smooth[i] = sum / count;
        }
        for (int i = 1; i < n; i++) if (!line.get(i).onBridge) smooth[i] = clamp(smooth[i], smooth[i - 1] - 0.125, smooth[i - 1] + 0.125);
        for (int i = n - 2; i >= 0; i--) if (!line.get(i).onBridge) smooth[i] = clamp(smooth[i], smooth[i + 1] - 0.125, smooth[i + 1] + 0.125);
        for (int i = 0; i < n; i++) {
            Sample p = line.get(i);
            double value = p.onBridge ? smooth[i] : clamp(smooth[i], ground[i] - 3, ground[i] + 3);
            p.top = Math.round(value * 2) / 2.0;
        }
    }

    private static Settings.Bridge resolve(Settings.Bridge choice, boolean gap, double span) {
        if (choice == Settings.Bridge.AUTO) {
            if (gap) return span <= 6 ? Settings.Bridge.PLANKS : span <= 16 ? Settings.Bridge.ARCHED : Settings.Bridge.GARDEN;
            return span <= 7 ? Settings.Bridge.STEPPING : span <= 18 ? Settings.Bridge.ARCHED : Settings.Bridge.DOCK;
        }
        if (gap && choice == Settings.Bridge.STEPPING) return Settings.Bridge.PLANKS;
        if (gap && choice == Settings.Bridge.DOCK) return Settings.Bridge.GARDEN;
        return choice;
    }

    private static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }

    // ---- blocks ----

    private record Column(int x, int z) {}
    private record Near(double d, int i) {}

    private static void rasterise(Plan plan, Settings st, Terrain t) {
        double radius = st.width == 1 ? 0.6 : st.width / 2.0;
        double reach = Math.max(radius, 1) + 2.2;
        Map<Column, Near> columns = new LinkedHashMap<>();
        for (int i = 0; i < plan.line.size(); i++) {
            Sample p = plan.line.get(i);
            for (int x = (int) Math.floor(p.x - reach); x <= (int) Math.floor(p.x + reach); x++)
                for (int z = (int) Math.floor(p.z - reach); z <= (int) Math.floor(p.z + reach); z++) {
                    double d = Math.hypot(x + 0.5 - p.x, z + 0.5 - p.z);
                    Near old = columns.get(new Column(x, z));
                    if (d <= reach && (old == null || d < old.d)) columns.put(new Column(x, z), new Near(d, i));
                }
        }
        // every block the line crosses is path, with no corner-only joins
        Column last = null;
        for (int i = 0; i < plan.line.size(); i++) {
            Sample p = plan.line.get(i);
            Column here = new Column((int) Math.floor(p.x), (int) Math.floor(p.z));
            if (last != null && last.x != here.x && last.z != here.z) columns.put(new Column(last.x, here.z), new Near(0, i));
            if (!here.equals(last)) columns.put(here, new Near(0, i));
            last = here;
        }
        Map<Column, Double> tops = new HashMap<>();
        columns.forEach((c, near) -> {
            Sample p = plan.line.get(near.i);
            double walk = !p.onBridge ? radius : p.bridge == Settings.Bridge.STEPPING ? -1 : Math.max(radius, 1) + (p.bridge == Settings.Bridge.DOCK ? 0.5 : 0);
            if (near.d <= walk + 0.01) tops.put(c, p.top);
        });
        // add a half step wherever two neighbouring blocks would need a jump
        int[][] around = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int pass = 0; pass < 4; pass++)
            for (var e : tops.entrySet()) {
                double mine = e.getValue(), highest = mine;
                for (int[] a : around) {
                    double other = tops.getOrDefault(new Column(e.getKey().x + a[0], e.getKey().z + a[1]), mine);
                    if (other - mine <= 1.5) highest = Math.max(highest, other);
                }
                if (highest - mine >= 1) e.setValue(highest - 0.5);
            }
        Set<Integer> posts = new HashSet<>();
        for (var e : columns.entrySet()) {
            int x = e.getKey().x, z = e.getKey().z;
            double d = e.getValue().d;
            Sample p = plan.line.get(e.getValue().i);
            double[] side = normal(plan.line, e.getValue().i);
            int sign = (x + 0.5 - p.x) * side[0] + (z + 0.5 - p.z) * side[1] >= 0 ? 1 : -1;
            double top = tops.getOrDefault(e.getKey(), p.top);
            if (p.onBridge) bridge(plan, st, t, x, z, d, radius, top, p, sign, posts);
            else if (d <= radius + 0.01) ground(plan, st, t, x, z, d, radius, top);
            else if (d <= radius + 1.6) decorate(plan, st, t, x, z, d - radius, p, sign, posts);
        }
    }

    private static void ground(Plan plan, Settings st, Terrain t, int x, int z, double d, double radius, double top) {
        Style style = st.style;
        int n = (int) Math.floor(top);
        boolean half = top - n >= 0.5;
        double roll = roll(x, z, st.seed);
        String block = style.main[(int) (roll * style.main.length)];
        if (st.edges && st.width >= 3 && d > radius - 1) block = style.edge;
        if (style == Style.RUTS && st.width >= 3) block = d > radius * 0.3 && d < radius * 0.85 ? block.equals(style.edge) ? "coarse_dirt" : block : "grass_block";
        if (!put(plan, t, x, n - 1, z, block)) return;
        if (half && !put(plan, t, x, n, z, style.slab)) return;
        for (int y = n - 2; y >= n - 4; y--) {
            Kind k = t.at(x, y, z);
            if (k != Kind.AIR && k != Kind.PLANT && k != Kind.WATER) break;
            plan.blocks.put(new Pos(x, y, z), "dirt");
        }
        clear(plan, t, x, half ? n + 1 : n, n + 3, z);
    }

    private static void bridge(Plan plan, Settings st, Terrain t, int x, int z, double d, double radius, double top, Sample p, int sign, Set<Integer> posts) {
        Style style = st.style;
        Settings.Bridge type = p.bridge;
        int n = (int) Math.floor(top), up = (int) Math.ceil(top), s = (int) p.s;
        if (type == Settings.Bridge.STEPPING) {
            if (d <= Math.max(0.75, radius - 0.5) && s % 2 == 0)
                put(plan, t, x, n - 1, z, roll(x, z, st.seed) < 0.5 ? "smooth_stone" : "mossy_cobblestone");
            return;
        }
        double deck = Math.max(radius, 1) + (type == Settings.Bridge.DOCK ? 0.5 : 0);
        boolean rails = type == Settings.Bridge.GARDEN || type == Settings.Bridge.ARCHED;
        boolean onDeck = d <= deck + 0.01, onRail = rails && !onDeck && d <= deck + 1.05;
        if (!onDeck && !onRail) return;
        if (onDeck) {
            boolean half = top - n >= 0.5;
            if (!put(plan, t, x, n - 1, z, style.planks())) return;
            if (half) put(plan, t, x, n, z, style.woodSlab());
            clear(plan, t, x, half ? n + 1 : n, n + 3, z);
        } else if (!put(plan, t, x, up - 1, z, style.planks())) return;

        boolean edge = onRail || d > deck - 1;
        if (edge && s % 4 == 0) { // supports reaching down
            for (int y = (onRail ? up : n) - 2; y > n - 14; y--) {
                Kind k = t.at(x, y, z);
                if (k != Kind.AIR && k != Kind.WATER && k != Kind.PLANT) break;
                plan.blocks.put(new Pos(x, y, z), style.fence() + (k == Kind.WATER ? "[waterlogged=true]" : ""));
            }
        }
        int station = s / (type == Settings.Bridge.ARCHED ? 4 : 5) * 2 + (sign > 0 ? 1 : 0);
        boolean lampHere = st.lights && (onRail || type == Settings.Bridge.DOCK && edge) && posts.add(station);
        if (lampHere) {
            put(plan, t, x, up, z, style.fence());
            put(plan, t, x, up + 1, z, style.fence());
            put(plan, t, x, up + 2, z, style.lamp());
        } else if (onRail) {
            boolean bush = type == Settings.Bridge.GARDEN && st.decoration > 0 && roll(x, z, st.seed + 3) < 0.12 * st.decoration;
            put(plan, t, x, up, z, bush ? style.bush : style.fence());
        } else if (type == Settings.Bridge.DOCK && edge && st.decoration > 0 && roll(x, z, st.seed + 5) < 0.07) {
            put(plan, t, x, up, z, "barrel[facing=up]");
        }
    }

    private static void decorate(Plan plan, Settings st, Terrain t, int x, int z, double out, Sample p, int sign, Set<Integer> posts) {
        Style style = st.style;
        int y = surface(t, x, z, (int) Math.floor(p.top) - 1);
        Kind floor = t.at(x, y, z), above = t.at(x, y + 1, z);
        if (floor != Kind.SOIL && floor != Kind.GROUND || above != Kind.AIR && above != Kind.PLANT || Math.abs(y + 1 - p.top) > 1.5) return;
        int s = (int) p.s, section = s / 9;
        String block = null, second = null;
        if (st.lights && out > 0.3 && sign == (section % 2 == 0 ? 1 : -1) && s % 9 >= 4 && posts.add(-1 - section)) {
            block = style.fence();
            second = style.lamp();
        } else if (st.edges && out <= 1.05 && (s / 11 + (sign > 0 ? 0 : 1)) % 3 == 0 && s % 11 > 1) {
            block = style.fence();
        } else if (roll(x, z, st.seed + 1) < new double[]{0, 0.12, 0.26, 0.45}[st.decoration]) {
            double kind = roll(x, z, st.seed + 2);
            if (kind < 0.55) {
                String flower = style.flowers[(int) (roll(x, z, st.seed + 4) * style.flowers.length)];
                // flowers need soil; dead bushes are happy on sand and terracotta too
                if (floor == Kind.SOIL || flower.equals("dead_bush")) block = flower;
            } else block = kind < 0.8 ? style.bush : style.rock;
        }
        if (block == null) return;
        plan.blocks.put(new Pos(x, y + 1, z), block);
        if (second != null) put(plan, t, x, y + 2, z, second);
        else if (above == Kind.PLANT && t.at(x, y + 2, z) == Kind.PLANT) plan.blocks.put(new Pos(x, y + 2, z), "air");
    }

    /** Plans a block unless something that must be kept is there; then it is marked red. */
    private static boolean put(Plan plan, Terrain t, int x, int y, int z, String block) {
        Kind k = t.at(x, y, z);
        Pos pos = new Pos(x, y, z);
        if (k == Kind.OTHER || k == Kind.LOG) {
            plan.blocked.add(pos);
            return false;
        }
        plan.blocks.put(pos, block);
        return true;
    }

    private static void clear(Plan plan, Terrain t, int x, int from, int to, int z) {
        for (int y = from; y <= to; y++) {
            Kind k = t.at(x, y, z);
            if (k == Kind.OTHER || k == Kind.LOG) plan.blocked.add(new Pos(x, y, z));
            else if (k != Kind.AIR && k != Kind.WATER) plan.blocks.put(new Pos(x, y, z), "air");
        }
    }

    private static void connectFences(Plan plan) {
        String[] names = {"east", "north", "south", "west"};
        int[][] step = {{1, 0}, {0, -1}, {0, 1}, {-1, 0}};
        for (var e : plan.blocks.entrySet()) {
            String spec = e.getValue();
            int bracket = spec.indexOf('[');
            String id = bracket < 0 ? spec : spec.substring(0, bracket);
            if (!id.endsWith("_fence")) continue;
            List<String> props = new ArrayList<>();
            if (bracket >= 0) props.add("waterlogged=true");
            Pos p = e.getKey();
            for (int i = 0; i < 4; i++) {
                String other = plan.blocks.get(new Pos(p.x + step[i][0], p.y, p.z + step[i][1]));
                if (other != null && other.contains("_fence")) props.add(names[i] + "=true");
            }
            e.setValue(props.isEmpty() ? id : id + "[" + String.join(",", props) + "]");
        }
    }

    static double roll(int x, int z, long seed) {
        long h = x * 341873128712L + z * 132897987541L + seed * 6364136223846793005L;
        h = (h ^ (h >>> 30)) * 0xbf58476d1ce4e5b9L;
        h = (h ^ (h >>> 27)) * 0x94d049bb133111ebL;
        return ((h ^ (h >>> 31)) >>> 11) * 0x1.0p-53;
    }
}
