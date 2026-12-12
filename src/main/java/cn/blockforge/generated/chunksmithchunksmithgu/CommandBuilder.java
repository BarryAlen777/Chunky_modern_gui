package cn.blockforge.generated.chunksmithchunksmithgu;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** 校验面板参数，生成当前前置的指令。 */
public final class CommandBuilder {
    public static final List<String> SHAPES = List.of("square", "circle", "diamond", "triangle", "star", "ellipse", "rectangle");
    private static final Pattern WORLD = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    private CommandBuilder() {}

    public static boolean validWorld(String world) {
        return world != null && WORLD.matcher(world).matches() && PrereqStatus.dimensions().contains(world);
    }

    public static List<String> validate() { return validate(false); }
    public static List<String> validateTrim() { return validate(true); }

    private static List<String> validate(boolean trim) {
        var problems = new ArrayList<String>();
        if (!validWorld(PanelState.world)) problems.add("请选择服务器上存在的维度");
        if (!SHAPES.contains(PanelState.shape)) problems.add("该形状不受当前前置支持");
        if (PanelState.radius < 1 || PanelState.radius > 1_000_000)
            problems.add(trim ? "保留半径需在 1 ~ 1000000 之间" : "半径需在 1 ~ 1000000 之间");
        if (shapeHasRadius2(PanelState.shape) && (PanelState.radius2 < 0 || PanelState.radius2 > 1_000_000))
            problems.add("第二半径需在 0（不用）~ 1000000 之间");
        if (trim || PanelState.centerMode.equals("coords")) {
            if (Math.abs((long) PanelState.centerX) > 30_000_000) problems.add("X 坐标超出世界边界");
            if (Math.abs((long) PanelState.centerZ) > 30_000_000) problems.add("Z 坐标超出世界边界");
        } else if (PanelState.centerMode.equals("here") && !PanelState.world.equals(PrereqStatus.currentDimension())) {
            problems.add("使用当前位置时，所选维度必须与玩家所在维度相同");
        }
        return problems;
    }

    public static boolean shapeHasRadius2(String shape) { return "ellipse".equals(shape) || "rectangle".equals(shape); }
    public static String command(String sub) { return PrereqStatus.rootCommand + " " + sub; }
    public static String startCommand() { return command("start"); }
    public static String taskCommand(String sub, String world) { return command(sub + " " + world); }

    public static List<String> buildSequence() {
        if (!PrereqStatus.prereqOk()) return List.of();
        String center = switch (PanelState.centerMode) {
            case "spawn" -> "spawn";
            case "coords" -> "center " + PanelState.centerX + " " + PanelState.centerZ;
            default -> "center";
        };
        String radius = "radius " + PanelState.radius;
        if (shapeHasRadius2(PanelState.shape) && PanelState.radius2 > 0) radius += " " + PanelState.radius2;
        return List.of(command("world " + PanelState.world), command("shape " + PanelState.shape), command(center), command(radius), startCommand());
    }

    public static String buildPreview() {
        if (!PrereqStatus.prereqOk()) return "# " + Lang.t("当前连接不能执行预生成指令");
        return "# " + PrereqStatus.modeName() + " · " + Lang.t("预生成任务") + "\n" + String.join("\n", buildSequence());
    }

    /** 完整清理请求不会继承服务端上次选中的范围，也不包含最终确认。 */
    static String trimRequest(String root, List<String> worlds, String world, String shape, int x, int z, int radius, int radius2) {
        if (!Set.of("cs", "chunksmith", "chunky").contains(root) || world == null || !WORLD.matcher(world).matches()
                || !worlds.contains(world) || shape == null || !SHAPES.contains(shape)
                || Math.abs((long) x) > 30_000_000 || Math.abs((long) z) > 30_000_000
                || radius < 1 || radius > 1_000_000) return null;
        boolean twoAxes = shapeHasRadius2(shape);
        if (twoAxes && (radius2 < 0 || radius2 > 1_000_000)) return null;
        return root + " trim " + world + " " + shape + " " + x + " " + z + " " + radius + " "
                + (twoAxes && radius2 > 0 ? radius2 : radius) + " outside";
    }

    public static String buildTrimRequest() {
        if (!PrereqStatus.supports("trim") || !PrereqStatus.supports("confirm")) return null;
        return trimRequest(PrereqStatus.rootCommand, PrereqStatus.dimensions(), PanelState.world, PanelState.shape,
                PanelState.centerX, PanelState.centerZ, PanelState.radius, PanelState.radius2);
    }

    public static List<String> parsePreviewLines(String text) {
        var out = new ArrayList<String>();
        for (String line : text.split("\n")) {
            String cleaned = line.trim();
            if (cleaned.startsWith("/")) cleaned = cleaned.substring(1).trim();
            if (!cleaned.isEmpty() && !cleaned.startsWith("#")) out.add(cleaned.replaceAll("\\s+", " "));
        }
        return out;
    }

    /** 允许编辑范围，拒绝危险子命令、重复设置和继承上次选择的启动预览。 */
    public static String previewSanityCheck(List<String> lines) {
        var settings = new HashSet<String>();
        String world = null;
        String shape = null;
        boolean started = false;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String[] p = line.split("\\s+");
            if (p.length < 2 || !p[0].equals(PrereqStatus.rootCommand) || !PrereqStatus.supports(p[1]))
                return "预览中有当前前置不支持的指令：" + line;
            String sub = p[1];
            boolean valid = switch (sub) {
                case "world" -> i == 0 && p.length == 3 && validWorld(p[2]);
                case "shape" -> p.length == 3 && SHAPES.contains(p[2]);
                case "spawn" -> p.length == 2;
                case "center" -> p.length == 2 && PrereqStatus.currentDimension().equals(world)
                        || p.length == 4 && integerIn(p[2], -30_000_000, 30_000_000) && integerIn(p[3], -30_000_000, 30_000_000);
                case "radius" -> (p.length == 3 || p.length == 4 && shapeHasRadius2(shape) && integerIn(p[3], 1, 1_000_000))
                        && integerIn(p[2], 1, 1_000_000) && shape != null;
                case "start" -> i == lines.size() - 1 && p.length == 2 && settings.equals(Set.of("world", "shape", "center", "radius"));
                default -> false;
            };
            if (!valid || !settings.add(sub.equals("spawn") ? "center" : sub))
                return "预览中有不允许的指令或无效参数：" + line;
            if (sub.equals("world")) world = p[2];
            if (sub.equals("shape")) shape = p[2];
            if (sub.equals("start")) started = true;
        }
        return started ? null : "预览必须包含完整的范围设置和一条启动指令";
    }

    private static boolean integerIn(String value, int min, int max) {
        try {
            int n = Integer.parseInt(value);
            return n >= min && n <= max;
        } catch (NumberFormatException e) { return false; }
    }
}
