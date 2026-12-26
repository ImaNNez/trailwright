package trailwright;

public final class Settings {
    public enum Curve {
        STRAIGHT("Straight", 0), NORMAL("Smooth", 1), ROUND("Round", 1.6), WINDING("Winding", 1);
        final String label; final double factor;
        Curve(String label, double factor) { this.label = label; this.factor = factor; }
    }

    public enum Bridge {
        AUTO("Auto"), GARDEN("Garden bridge"), ARCHED("Arched bridge"), STEPPING("Stepping stones"), DOCK("Dock"), PLANKS("Simple planks");
        final String label;
        Bridge(String label) { this.label = label; }
    }

    Style style = Style.VILLAGE;
    int width = 3;
    Curve curve = Curve.NORMAL;
    int decoration = 1; // 0 none, 1 light, 2 normal, 3 lush
    boolean edges = true, lights = true, avoid = true;
    Bridge bridge = Bridge.AUTO;
    long seed = 1;
}
