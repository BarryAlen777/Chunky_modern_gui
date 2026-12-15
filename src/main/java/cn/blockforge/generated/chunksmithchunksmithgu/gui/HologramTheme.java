package cn.blockforge.generated.chunksmithchunksmithgu.gui;

import cn.blockforge.generated.chunksmithchunksmithgu.Lang;
import cn.blockforge.generated.chunksmithchunksmithgu.Settings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** 透明玻璃底与细线控件；任务页的投影图形单独绘制。 */
final class HologramTheme {
    static final int INK = 0xFFE6FAFF, SOFT = 0xFFBFDBE9, MUTED = 0xFF8BA4B3;
    static final int CYAN = 0xFF9DECFB, LILAC = 0xFFB4BEFF;
    static final int EDGE = 0x617CC5DC, RED = 0xFFFFA6AC, AMBER = 0xFFFFDAA5, GREEN = 0xFFA7F4CE;

    private HologramTheme() {}

    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fillGradient(x, y, x + w, y + h, 0x9E10182C, 0xA80D202E);
        Theme.stroke(g, x, y, x + w, y + h, 0x557CC5DC);
        g.fill(x + 12, y + 35, x + w - 12, y + 36, EDGE);
        g.fill(x + 12, y + h - 35, x + w - 12, y + h - 34, EDGE);
        if (Settings.decorations) {
            int c = 0xCEC0F6FF;
            for (int i = 0; i < 2; i++) {
                int dx = i == 0 ? x : x + w - 1;
                int a = i == 0 ? dx : dx - 13;
                g.fill(a, y, a + 14, y + 1, c);
                g.fill(a, y + h - 1, a + 14, y + h, c);
                g.fill(dx, y + 1, dx + 1, y + 11, c);
                g.fill(dx, y + h - 11, dx + 1, y + h - 1, c);
            }
        }
    }

    static void header(GuiGraphics g, int width, String rawTitle) {
        Font f = Minecraft.getInstance().font;
        String title = Lang.t(rawTitle);
        g.fill(24, 17, 35, 18, CYAN);
        g.drawString(f, "CHUNK / HOLO", 41, 13, SOFT, false);
        g.drawString(f, title, (width - f.width(title)) / 2, 13, INK, false);
        String name = Lang.t("全息投影");
        g.drawString(f, name, width - 24 - f.width(name), 13, CYAN, false);
    }

    static void card(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0x6A0B202E);
        Theme.stroke(g, x, y, x + w, y + h, EDGE);
        g.fill(x, y, x + 14, y + 1, CYAN);
    }

    static void button(GuiGraphics g, int x, int y, int w, int h, boolean hover, boolean pressed,
                       boolean active, boolean emphasized, boolean danger) {
        int edge = !active ? 0x527791A1 : danger ? 0xC9F38E9D : hover || emphasized ? CYAN : EDGE;
        int face = !active ? 0x9C101F2B : danger && (hover || emphasized) ? 0xDB522D41
                : hover || emphasized ? 0xD62B596F : 0xBA102C3D;
        if (pressed) y++;
        // 斜切去掉左上、右下角，和赛博仪表的厚底方块区分开。
        g.fill(x + 3, y, x + w, y + 1, edge);
        g.fill(x, y + h - 1, x + w - 3, y + h, edge);
        g.fill(x, y + 3, x + 1, y + h - 1, edge);
        g.fill(x + w - 1, y + 1, x + w, y + h - 3, edge);
        for (int i = 1; i <= 2; i++) {
            g.fill(x + 3 - i, y + i, x + 4 - i, y + i + 1, edge);
            g.fill(x + w - 4 + i, y + h - 1 - i, x + w - 3 + i, y + h - i, edge);
        }
        g.fill(x + 1, y + 3, x + w - 1, y + h - 3, face);
        g.fill(x + 3, y + 1, x + w - 1, y + 3, face);
        g.fill(x + 1, y + h - 3, x + w - 3, y + h - 1, face);
    }
}
