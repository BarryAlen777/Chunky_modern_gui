package cn.blockforge.generated.chunksmithchunksmithgu;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 表单 → 指令序列的构建与校验。输出用 ChunkSmith 的根命令（cs/chunky，运行期由命令树探测决定）。
 */
public final class CommandBuilder {

    private static final Pattern WORLD_OK = Pattern.compile("(?:[a-z0-9_.-]+:)?[a-z0-9_.-]+(?:/[a-z0-9_.-]+)*");

    private CommandBuilder() {
    }

    /** 校验表单，返回问题列表（空 = 全部合法）。 */
    public static List<String> validate() {
        List<String> problems = new ArrayList<>();
        String w = PanelState.world == null ? "" : PanelState.world.trim();
        if (w.isEmpty() || !WORLD_OK.matcher(w).matches())
            problems.add("请输入有效维度编号，例如 minecraft:overworld");
        if (PanelState.radius < 1 || PanelState.radius > 1_000_000)
            problems.add("半径需在 1 ~ 1000000 之间");
        if (PanelState.radius2 < 0 || PanelState.radius2 > 1_000_000)
            problems.add("第二半径需在 0（不用）~ 1000000 之间");
        if (PanelState.centerMode.equals("coords")) {
            if (PanelState.centerX < -30_000_000 || PanelState.centerX > 30_000_000)
                problems.add("X 坐标超出世界边界");
            if (PanelState.centerZ < -30_000_000 || PanelState.centerZ > 30_000_000)
                problems.add("Z 坐标超出世界边界");
        }
        return problems;
    }

    /** 校验清理页的维度、保留半径和中心坐标。 */
    public static List<String> validateTrim() {
        List<String> problems = new ArrayList<>();
        String w = PanelState.world == null ? "" : PanelState.world.trim();
        if (w.isEmpty() || !WORLD_OK.matcher(w).matches())
            problems.add("请输入有效维度编号，例如 minecraft:overworld");
        if (PanelState.radius < 1 || PanelState.radius > 1_000_000)
            problems.add("保留半径需在 1 ~ 1000000 之间");
        if (PanelState.radius2 < 0 || PanelState.radius2 > 1_000_000)
            problems.add("第二半径需在 0（不用）~ 1000000 之间");
        if (PanelState.centerMode.equals("coords")) {
            if (PanelState.centerX < -30_000_000 || PanelState.centerX > 30_000_000)
                problems.add("X 坐标超出世界边界");
            if (PanelState.centerZ < -30_000_000 || PanelState.centerZ > 30_000_000)
                problems.add("Z 坐标超出世界边界");
        }
        return problems;
    }

    /** 椭圆可单独设置 Z 轴半径。Chunksmith 4 的星形只使用主半径。 */
    public static boolean shapeHasRadius2(String shape) {
        return shape.equals("ellipse");
    }

    /** 生成完整指令序列（含选择与启动，逐行）。 */
    public static List<String> buildSequence() {
        List<String> l = new ArrayList<>(buildSelection());
        l.add(startCommand());
        return l;
    }

    /** 最后补发的那条启动指令。 */
    public static String startCommand() {
        return PrereqStatus.rootCommand + " start";
    }

    /** 生成设置范围的指令序列，供生成和清理共用。 */
    public static List<String> buildSelection() {
        String cs = PrereqStatus.rootCommand;
        List<String> l = new ArrayList<>();
        l.add(cs + " world " + PanelState.world.trim());
        l.add(cs + " " + PrereqStatus.SHAPE_COMMAND + " " + PanelState.shape);
        l.addAll(centerLines());
        l.add(radiusLine());
        return l;
    }

    /** 半径行：带第二半径的形状且填了值就发两个参数。 */
    private static String radiusLine() {
        String cs = PrereqStatus.rootCommand;
        if (shapeHasRadius2(PanelState.shape) && PanelState.radius2 > 0)
            return cs + " radius " + PanelState.radius + " " + PanelState.radius2;
        return cs + " radius " + PanelState.radius;
    }

    /** 中心：当前位置 / 世界出生点 / 指定坐标。 */
    private static List<String> centerLines() {
        String cs = PrereqStatus.rootCommand;
        List<String> l = new ArrayList<>();
        switch (PanelState.centerMode) {
            case "spawn" -> l.add(cs + " spawn");
            case "coords" -> l.add(cs + " center " + PanelState.centerX + " " + PanelState.centerZ);
            default -> l.add(cs + " center");
        }
        return l;
    }

    /** 预览文本（多行，行号注释用 # 开头，执行时跳过）。 */
    public static String buildPreview() {
        List<String> seq = buildSequence();
        StringBuilder sb = new StringBuilder();
        sb.append("# ChunkSmith 预生成任务\n");
        sb.append("# 形状 ").append(PanelState.shape)
          .append(" · 半径 ").append(PanelState.radius);
        if (shapeHasRadius2(PanelState.shape) && PanelState.radius2 > 0) sb.append('/').append(PanelState.radius2);
        sb.append(" · 中心 ").append(PanelState.centerMode).append('\n');
        for (String s : seq) sb.append(s).append('\n');
        return sb.toString();
    }

    /** 第二阶段的清理指令本身。 */
    public static String trimCommand() {
        return PrereqStatus.rootCommand + " trim";
    }

    /** 先设置范围，再请求服务端生成清理确认。最终确认由玩家单独发送。 */
    public static List<String> buildTrim() {
        List<String> l = new ArrayList<>(buildTrimSelection());
        l.add(PrereqStatus.rootCommand + " trim");
        return l;
    }

    /** 清理和生成用同一套范围参数。 */
    public static List<String> buildTrimSelection() {
        return buildSelection();
    }

    /** 把编辑过的预览文本拆成可执行行。 */
    public static List<String> parsePreviewLines(String text) {
        List<String> out = new ArrayList<>();
        for (String line : text.split("\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            if (t.startsWith("/")) t = t.substring(1);
            out.add(t);
        }
        return out;
    }

    /** 面板认识的形状名（手动预览里 pattern/shape 行只接受这些）。 */
    private static final List<String> KNOWN_SHAPES =
            List.of("square", "circle", "diamond", "triangle", "star", "ellipse");

    /** 已知的、参数不该越界的子命令之外，其它子命令一律放行（前置后面加命令不用改这里）。 */
    private static final Set<String> NO_ARG_CHECK = Set.of("start", "trim", "progress");

    /**
     * 手动编辑过的预览的防线（报告 P1-8）：
     *  1) 每一行都必须是本面板认可的根命令（{@code cs}/{@code chunky}），防止误粘贴别的命令；
     *  2) 对 {@code world/pattern/shape/radius/center} 做参数级范围检查，
     *     和表单校验同一套边界——手动预览不再"只查前缀、参数随便发"。
     * 返回 null = 没问题；否则返回中文问题描述。
     */
    public static String previewSanityCheck(List<String> lines) {
        String root = PrereqStatus.rootCommand == null ? "cs" : PrereqStatus.rootCommand;
        for (String l : lines) {
            String t = l.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            String body = t.startsWith("/") ? t.substring(1).trim() : t;
            if (!body.equals(root) && !body.startsWith(root + " ")) {
                return "预览里有不属于 /" + root + " 的行：" + t;
            }
            String[] parts = body.split("\\s+");
            if (parts.length < 2) continue;              // 光 "/cs" 没什么可查
            String sub = parts[1].toLowerCase(Locale.ROOT);
            if (NO_ARG_CHECK.contains(sub)) continue;
            if (sub.equals("world")) {
                if (parts.length >= 3 && !WORLD_OK.matcher(parts[2]).matches())
                    return "world 参数不是有效的维度编号：" + t;
            } else if (sub.equals("shape")) {
                if (parts.length >= 3 && !KNOWN_SHAPES.contains(parts[2].toLowerCase(Locale.ROOT)))
                    return "不认识这个形状：" + parts[2] + "（可用：square/circle/diamond/triangle/star/ellipse）";
            } else if (sub.equals("radius")) {
                int cnt = parts.length - 2;
                if (cnt < 1 || cnt > 2) return "radius 需要 1~2 个数字参数：" + t;
                for (int i = 2; i < parts.length; i++) {
                    Integer v = parseIntOrNull(parts[i]);
                    if (v == null) return "radius 参数不是整数：" + t;
                    if (v < 1 || v > 1_000_000) return "radius 需在 1 ~ 1000000 之间：" + t;
                }
            } else if (sub.equals("center")) {
                int cnt = parts.length - 2;
                if (cnt == 0) continue;                   // 当前位置
                if (cnt != 2) return "center 需要 0 或 2 个坐标参数：" + t;
                for (int i = 2; i < parts.length; i++) {
                    Integer v = parseIntOrNull(parts[i]);
                    if (v == null) return "center 坐标不是整数：" + t;
                    if (v < -30_000_000 || v > 30_000_000) return "center 坐标超出世界边界：" + t;
                }
            }
        }
        return null;
    }

    private static Integer parseIntOrNull(String s) {
        try { return Integer.valueOf(s); } catch (NumberFormatException e) { return null; }
    }
}
