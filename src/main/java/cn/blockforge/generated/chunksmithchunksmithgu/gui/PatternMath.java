package cn.blockforge.generated.chunksmithchunksmithgu.gui;

/**
 * 热力图上的生成范围示意，坐标用区块，表单半径用方块。
 */
public final class PatternMath {

    private PatternMath() {
    }

    record Selection(String shape, int cx, int cz, int rx, int rz) {
        boolean contains(int x, int z) {
            return inShape(shape, x - cx, z - cz, rx, rz);
        }
    }

    static Selection selection(String shape, int cx, int cz, int radius, int radius2) {
        if (radius < 1 || radius > 1_000_000 || radius2 < 0 || radius2 > 1_000_000) return null;
        int rz = (shape.equals("ellipse") || shape.equals("rectangle")) && radius2 > 0 ? radius2 : radius;
        return new Selection(shape, cx, cz, (radius + 15) / 16, (rz + 15) / 16);
    }

    private static boolean inShape(String shape, double dx, double dz, double r, double ry) {
        double x = dx / (r + 0.5), z = dz / (ry + 0.5);
        return switch (shape) {
            case "circle", "ellipse" -> x * x + z * z <= 1;
            case "diamond" -> Math.abs(dx) + Math.abs(dz) <= r;
            case "triangle" -> Math.abs(dx) * 2 + dz <= r && dz >= -r; // 近似：等腰三角形
            case "rectangle" -> Math.abs(dx) <= r && Math.abs(dz) <= ry;
            case "star" -> {
                // 五角星近似：极坐标 |cos(2.5θ)| 调制
                double dist = Math.hypot(dx, dz);
                if (dist > r) yield false;
                double ang = Math.atan2(dz, dx);
                double mod = 0.55 + 0.45 * Math.abs(Math.cos(2.5 * ang));
                yield dist <= r * mod;
            }
            default -> Math.abs(dx) <= r && Math.abs(dz) <= r; // square
        };
    }
}
