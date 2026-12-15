package cn.blockforge.generated.chunksmithchunksmithgu.gui;

import cn.blockforge.generated.chunksmithchunksmithgu.Lang;
import cn.blockforge.generated.chunksmithchunksmithgu.PrereqStatus;
import cn.blockforge.generated.chunksmithchunksmithgu.Settings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** 赛博夜城：深色金属、切角和克制的霓虹标记，不使用木框贴图。 */
final class CyberTheme {
    static final int BASE = 0xFF12121D, CARD = 0xFF191827, SLOT = 0xFF10101B;
    static final int EDGE = 0xFF3D3C55, LILAC = 0xFFBAA9F3;
    static final int INK = 0xFFF1EEFD, SOFT = 0xFFB1ACC4, MUTED = 0xFF8A859F;
    static final int MINT = 0xFF9AFFF2, TEAL = 0xFF49D8CD;
    static final int RED = 0xFFFF9FB8, AMBER = 0xFFFFCC84, GREEN = 0xFFC5EF96;

    private CyberTheme() {}

    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x + 3, y + 3, x + w + 4, y + h + 4, 0x70000000);
        box(g, x, y, w, h, 9, BASE, EDGE);
        if (Settings.decorations) {
            corner(g, x, y, w, h, 9, 96, TEAL, false);
            corner(g, x, y, w, h, 9, 49, LILAC, true);
        }
        g.fill(x + 18, y + 34, x + w - 18, y + 35, EDGE);
        g.fill(x + 18, y + h - 35, x + w - 18, y + h - 34, EDGE);
    }

    static void header(GuiGraphics g, int width, int page, int count, String title) {
        Font f = Minecraft.getInstance().font;
        String brand = PrereqStatus.modeName();
        if (brand.isEmpty()) brand = "ChunkSmith GUI";
        g.fill(25, 12, 29, 22, TEAL);
        g.drawString(f, brand, 36, 13, INK, false);
        g.drawString(f, "/  " + Lang.t(title), 49 + f.width(brand), 13, SOFT, false);
        box(g, width - 94, 9, 70, 16, 4, CARD, EDGE);
        String index = "0" + page + " / 0" + count;
        g.drawString(f, index, width - 59 - f.width(index) / 2, 13, LILAC, false);
    }

    static void card(GuiGraphics g, int x, int y, int w, int h) {
        box(g, x, y, w, h, 7, CARD, EDGE);
        if (Settings.decorations) corner(g, x, y, w, h, 7, 65, 0xFF877BAE, false);
    }

    static void button(GuiGraphics g, int x, int y, int w, int h, boolean hover,
                       boolean pressed, boolean active, boolean selected, boolean danger) {
        int bg = !active ? 0xFF161522 : danger ? (hover ? 0xFF39202F : 0xFF281B29)
                : selected || hover ? 0xFF183235 : pressed ? SLOT : 0xFF201F30;
        int edge = !active ? 0xFF2C2A3C : danger ? (hover ? RED : 0xFF674154)
                : selected || hover ? 0xFF4E9C98 : EDGE;
        box(g, x, y, w, h, 4, bg, edge);
        if (active && (selected || hover)) {
            g.fill(x + 5, y + h - 2, x + w - 5, y + h - 1, danger ? RED : TEAL);
        }
    }

    /** 只分割切角区域，平直部分用整块矩形，避免逐行绘制整个面板。 */
    static void box(GuiGraphics g, int x, int y, int w, int h, int cut, int bg, int edge) {
        g.fill(x, y + cut, x + w, y + h - cut, bg);
        g.fill(x, y + cut, x + 1, y + h - cut, edge);
        g.fill(x + w - 1, y + cut, x + w, y + h - cut, edge);
        for (int i = 0; i < cut; i++) {
            int inset = cut - i, row = y + i;
            g.fill(x + inset, row, x + w, row + 1, i == 0 ? edge : bg);
            g.fill(x + inset, row, x + inset + 1, row + 1, edge);
            g.fill(x + w - 1, row, x + w, row + 1, edge);
            row = y + h - 1 - i;
            g.fill(x, row, x + w - inset, row + 1, i == 0 ? edge : bg);
            g.fill(x, row, x + 1, row + 1, edge);
            g.fill(x + w - inset - 1, row, x + w - inset, row + 1, edge);
        }
    }

    private static void corner(GuiGraphics g, int x, int y, int w, int h, int cut, int len, int color, boolean end) {
        for (int i = 0; i < cut; i++) {
            int px = end ? x + w - 1 - cut + i : x + cut - i;
            int py = end ? y + h - 1 - i : y + i;
            g.fill(px, py, px + 1, py + 1, color);
        }
        if (end) {
            g.fill(x + w - len, y + h - 1, x + w - cut, y + h, color);
            g.fill(x + w - 1, y + h - cut - 16, x + w, y + h - cut, color);
        } else {
            g.fill(x + cut, y, x + len, y + 1, color);
            g.fill(x, y + cut, x + 1, y + cut + 12, color);
        }
    }
}
