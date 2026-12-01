package cn.blockforge.generated.chunksmithchunksmithgu;

import java.util.Locale;
import java.util.regex.Pattern;

/** 将前置模组的范围设置成功回包对应到等候中的指令。 */
final class SelectionReply {
    private static final int WORLD = 1;
    private static final int SHAPE = 2;
    private static final int CENTER = 4;
    private static final int RADIUS = 8;
    private static final int PATTERN = 16;
    private static final Pattern PREFIX = Pattern.compile("(?i)^\\[(?:chunksmith|chunky)]\\s*");

    private SelectionReply() {}

    static int expected(String subcommand) {
        return switch (subcommand) {
            case "world" -> WORLD;
            case "shape" -> SHAPE;
            case "center", "spawn" -> CENTER;
            case "radius" -> RADIUS;
            case "pattern" -> PATTERN;
            case "worldborder", "corners" -> CENTER | RADIUS | SHAPE;
            default -> 0;
        };
    }

    static int received(String text) {
        var prefix = PREFIX.matcher(text);
        if (!prefix.find()) return 0;
        String message = text.substring(prefix.end()).toLowerCase(Locale.ROOT);
        if (startsWith(message, "world changed to ", "世界被改变为 ", "世界已變更為 ")) return WORLD;
        if (startsWith(message, "shape changed to ", "预生成形状已更改为 ", "已將形狀變更為 ")) return SHAPE;
        if (startsWith(message, "center changed to ", "预生成中心转移至 ", "中心點變更至 ", "中心點已改為： ")) return CENTER;
        if (startsWith(message, "radius changed to ", "radius changed for x to ", "世界加载半径已更改为 ",
                "对 x 的半径已更改为 ", "已將範圍半徑變更為 ", "對 x 的半徑已變更為 ")) return RADIUS;
        if (startsWith(message, "pattern changed to ", "预生成方案改为 ", "預生成方案改為 ")) return PATTERN;
        return 0;
    }

    private static boolean startsWith(String message, String... prefixes) {
        for (String prefix : prefixes) {
            if (message.length() > prefix.length() && message.startsWith(prefix)) return true;
        }
        return false;
    }
}
