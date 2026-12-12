package cn.blockforge.generated.chunksmithchunksmithgu;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

public final class CommandBuilder {
    public static final List<String> SMITH_SHAPES = List.of("square", "circle", "diamond", "triangle", "star", "oval");
    public static final List<String> CHUNKY_SHAPES = List.of("square", "circle", "diamond", "triangle", "star", "ellipse", "rectangle");
    private static final Pattern SMITH_WORLD = Pattern.compile("[A-Za-z0-9_\\-.]+");
    private static final Pattern CHUNKY_WORLD = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final Set<String> SETUP = Set.of("world", "shape", "pattern", "center", "spawn", "radius");

    private CommandBuilder() {}

    public static List<String> shapes() { return PrereqStatus.usesDimensionIds() ? CHUNKY_SHAPES : SMITH_SHAPES; }
    public static boolean validWorld(String name) {
        return name != null && (PrereqStatus.usesDimensionIds()
                ? CHUNKY_WORLD.matcher(name).matches() && PrereqStatus.dimensions().contains(name)
                : SMITH_WORLD.matcher(name).matches());
    }

    public static List<String> validate() { return validate(false); }
    public static List<String> validateTrim() { return validate(true); }

    private static List<String> validate(boolean trim) {
        List<String> problems = new ArrayList<>();
        if (!validWorld(PanelState.world.trim())) problems.add(PrereqStatus.isChunky()
                ? "请选择服务器上存在的维度" : "世界名只允许字母数字与 _ - .");
        if (!shapes().contains(PanelState.shape)) problems.add("该形状不受当前前置支持");
        if (!integerIn(String.valueOf(PanelState.radius), 1, 1_000_000))
            problems.add(trim ? "保留半径需在 1 ~ 1000000 之间" : "半径需在 1 ~ 1000000 之间");
        if (shapeHasRadius2(PanelState.shape) && (PanelState.radius2 < 0 || PanelState.radius2 > 1_000_000))
            problems.add("第二半径需在 0（不用）~ 1000000 之间");
        if (!PrereqStatus.usesDimensionIds() && PanelState.shape.equals("star")
                && (PanelState.radius2 < 1 || PanelState.radius2 > PanelState.radius))
            problems.add("星形需要第二半径（大于 0，且不超过主半径）");
        if (PanelState.centerMode.equals("coords")) {
            if (Math.abs((long) PanelState.centerX) > 30_000_000) problems.add("X 坐标超出世界边界");
            if (Math.abs((long) PanelState.centerZ) > 30_000_000) problems.add("Z 坐标超出世界边界");
        }
        return problems;
    }

    public static boolean shapeHasRadius2(String shape) {
        return PrereqStatus.usesDimensionIds() ? shape.equals("ellipse") || shape.equals("rectangle")
                : shape.equals("star") || shape.equals("oval");
    }

    public static String command(String sub) { return PrereqStatus.rootCommand + " " + sub; }
    public static String startCommand() { return command("start"); }
    public static String trimCommand() { return command("trim"); }

    public static String taskCommand(String sub, String world) {
        return command(sub) + (PrereqStatus.usesDimensionIds() ? " " + world : "");
    }

    public static List<String> buildSelection() {
        String center = switch (PanelState.centerMode) {
            case "spawn" -> "spawn";
            case "coords" -> "center " + PanelState.centerX + " " + PanelState.centerZ;
            default -> "center";
        };
        String radius = "radius " + PanelState.radius;
        if (shapeHasRadius2(PanelState.shape) && PanelState.radius2 > 0) radius += " " + PanelState.radius2;
        return List.of(command("world " + PanelState.world.trim()),
                command(PrereqStatus.shapeCommand() + " " + PanelState.shape), command(center), command(radius));
    }

    public static List<String> buildSequence() {
        if (!PrereqStatus.prereqOk()) return List.of();
        List<String> lines = new ArrayList<>(buildSelection());
        lines.add(startCommand());
        return lines;
    }

    public static String buildPreview() {
        if (!PrereqStatus.prereqOk()) return "# " + Lang.t("当前连接不能执行预生成指令");
        return "# " + PrereqStatus.modeName() + " · " + Lang.t("预生成任务") + "\n" + String.join("\n", buildSequence());
    }

    /** 支持维度参数的前置一次提交完整清理范围，不发送共享确认指令。 */
    static String dimensionTrimRequest(String root, List<String> worlds, String world, String shape, int x, int z, int radius, int radius2) {
        if (world == null || !CHUNKY_WORLD.matcher(world).matches() || !worlds.contains(world)
                || shape == null || !CHUNKY_SHAPES.contains(shape)
                || Math.abs((long) x) > 30_000_000 || Math.abs((long) z) > 30_000_000
                || radius < 1 || radius > 1_000_000) return null;
        boolean twoAxes = shape.equals("ellipse") || shape.equals("rectangle");
        if (twoAxes && (radius2 < 0 || radius2 > 1_000_000)) return null;
        int radiusZ = twoAxes && radius2 > 0 ? radius2 : radius;
        return root + " trim " + world + " " + shape + " " + x + " " + z + " " + radius + " " + radiusZ + " outside";
    }

    public static String buildDimensionTrimRequest() {
        if (!PrereqStatus.usesDimensionIds()) return null;
        return dimensionTrimRequest(PrereqStatus.rootCommand, PrereqStatus.dimensions(), PanelState.world, PanelState.shape,
                PanelState.centerX, PanelState.centerZ, PanelState.radius, PanelState.radius2);
    }

    public static List<String> buildTrimSelection() { return buildSelection(); }
    public static List<String> buildTrim() {
        List<String> lines = new ArrayList<>(buildTrimSelection());
        lines.add(trimCommand());
        return lines;
    }

    public static List<String> parsePreviewLines(String text) {
        List<String> out = new ArrayList<>();
        for (String line : text.split("\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            if (t.startsWith("/")) t = t.substring(1).trim();
            if (!t.isEmpty()) out.add(t.replaceAll("\\s+", " "));
        }
        return out;
    }

    public static String previewSanityCheck(List<String> lines) {
        int starts = 0;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String[] p = line.split("\\s+");
            if (p.length < 2 || !p[0].equals(PrereqStatus.rootCommand) || !PrereqStatus.supports(p[1]))
                return "预览中有当前前置不支持的指令：" + line;
            String sub = p[1];
            boolean valid;
            if (sub.equals("start")) valid = ++starts == 1 && i == lines.size() - 1 && p.length == 2;
            else if (sub.equals("set") && !PrereqStatus.isChunky()) valid = p.length == 4;
            else if (!SETUP.contains(sub)) valid = false;
            else if (sub.equals("world")) valid = p.length == 3 && validWorld(p[2]);
            else if (sub.equals(PrereqStatus.shapeCommand())) valid = p.length == 3 && shapes().contains(p[2]);
            else if (sub.equals("spawn")) valid = p.length == 2;
            else if (sub.equals("center")) valid = p.length == 2 || p.length == 4
                    && integerIn(p[2], -30_000_000, 30_000_000) && integerIn(p[3], -30_000_000, 30_000_000);
            else if (sub.equals("radius")) valid = (p.length == 3 || p.length == 4)
                    && integerIn(p[2], 1, 1_000_000) && (p.length == 3 || integerIn(p[3], 1, 1_000_000));
            else valid = false;
            if (!valid) return "预览中有不允许的指令或无效参数：" + line;
        }
        return null;
    }

    /** 已逐行校验过的 Chunky 启动预览必须完整，不能继承服务端上次的选择。 */
    public static boolean isCompleteChunkySelection(List<String> setup, String worldCommand) {
        if (setup.size() != 4 || !setup.get(0).equals(worldCommand)) return false;
        Set<String> settings = new HashSet<>();
        for (String line : setup) {
            String[] parts = line.split("\\s+");
            if (parts.length < 2) return false;
            settings.add(parts[1].equals("spawn") ? "center" : parts[1]);
        }
        return settings.equals(Set.of("world", "shape", "center", "radius"));
    }

    private static boolean integerIn(String s, int min, int max) {
        try {
            int n = Integer.parseInt(s);
            return n >= min && n <= max;
        } catch (NumberFormatException e) { return false; }
    }
}
