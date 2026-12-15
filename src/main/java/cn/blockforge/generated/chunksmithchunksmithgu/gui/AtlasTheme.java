package cn.blockforge.generated.chunksmithchunksmithgu.gui;

import cn.blockforge.generated.chunksmithchunksmithgu.ChunkSmithGuiMod;
import cn.blockforge.generated.chunksmithchunksmithgu.Lang;
import cn.blockforge.generated.chunksmithchunksmithgu.Settings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** 暖色纸面、制图刻度和苔绿色墨水。坐标沿用自然像素的面板布局。 */
final class AtlasTheme {
    static final int INK = 0xFF353E2D;
    static final int SOFT = 0xFF575540;
    static final int EDGE = 0xFF9E9271;
    static final int MOSS = 0xFF4D6941;
    static final int MOSS_LIGHT = 0xFF71865C;
    private static final int PARCH = 0xFFF2E8CB;
    private static final int PAPER = 0xFFF9F1DA;
    private static final ResourceLocation MAP_ICON = ResourceLocation.fromNamespaceAndPath(
            ChunkSmithGuiMod.MOD_ID, "textures/gui/atlas_map.png");

    static void mapIcon(GuiGraphics g, int x, int y) {
        g.blit(MAP_ICON, x, y, 15, 15, 0F, 0F, 64, 64, 64, 64);
    }

    private AtlasTheme() {}

    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x + 3, y + 4, x + w + 3, y + h + 4, 0x66000000);
        g.fill(x, y, x + w, y + h, 0xFFD7C7A2);
        Theme.stroke(g, x, y, x + w, y + h, 0xFF796748);
        g.fillGradient(x + 4, y + 4, x + w - 4, y + h - 4, 0xFFECE0C0, PARCH);
        Theme.stroke(g, x + 6, y + 6, x + w - 6, y + h - 6, 0xFFB9A985);
        g.fill(x + 12, y + h - 35, x + w - 12, y + h - 34, 0xFFBCAB85);
        if (!Settings.decorations) return;
        for (int dx = 24; dx <= w - 24; dx += 12) {
            int len = (dx % 48 == 24) ? 3 : 1;
            g.fill(x + dx, y + 7, x + dx + 1, y + 7 + len, EDGE);
            g.fill(x + dx, y + h - 7 - len, x + dx + 1, y + h - 7, EDGE);
        }
        for (int dy = 24; dy <= h - 24; dy += 12) {
            int len = (dy % 48 == 24) ? 3 : 1;
            g.fill(x + 7, y + dy, x + 7 + len, y + dy + 1, EDGE);
            g.fill(x + w - 7 - len, y + dy, x + w - 7, y + dy + 1, EDGE);
        }
        corner(g, x + 11, y + 11, 1, 1);
        corner(g, x + w - 12, y + 11, -1, 1);
        corner(g, x + 11, y + h - 12, 1, -1);
        corner(g, x + w - 12, y + h - 12, -1, -1);
    }

    private static void corner(GuiGraphics g, int x, int y, int dx, int dy) {
        int endX = x + 8 * dx, endY = y + 8 * dy;
        g.fill(Math.min(x, endX), y, Math.max(x, endX) + 1, y + 1, MOSS);
        g.fill(x, Math.min(y, endY), x + 1, Math.max(y, endY) + 1, MOSS);
        g.fill(x + 3 * dx, y + 3 * dy, x + 3 * dx + 1, y + 3 * dy + 1, MOSS);
    }

    static void title(GuiGraphics g, int cx, int y, String rawTitle) {
        Font f = Minecraft.getInstance().font;
        String s = Lang.t(rawTitle);
        int tw = f.width(s), half = Math.max(56, (int) Math.ceil(tw * 0.675) + 14);
        int cy = y + 21;
        g.fill(cx - half - 52, cy, cx - half, cy + 1, EDGE);
        g.fill(cx + half, cy, cx + half + 52, cy + 1, EDGE);
        g.fill(cx - half, cy - 1, cx - half + 3, cy + 2, MOSS);
        g.fill(cx + half - 3, cy - 1, cx + half, cy + 2, MOSS);
        // 标题略大于普通标签，边框和刻度仍使用虚拟像素。
        g.pose().pushPose();
        try {
            g.pose().translate(cx, y + 15, 0);
            g.pose().scale(1.35f, 1.35f, 1);
            g.drawString(f, s, -tw / 2, 0, INK, false);
        } finally {
            g.pose().popPose();
        }
    }

    static void card(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, PAPER);
        Theme.stroke(g, x - 1, y - 1, x + w + 1, y + h + 1, EDGE);
    }

    static void button(GuiGraphics g, int x, int y, int w, int h,
                       boolean hover, boolean down, boolean active, boolean secondary, boolean selected) {
        int face = !active ? 0xFFE7DEC6 : selected ? 0xFFD5E1BC : hover ? 0xFFE1E8CF
                : secondary ? 0xFFEDE7D2 : PAPER;
        int dy = down ? 1 : 0;
        g.fill(x, y + dy, x + w, y + h + dy, face);
        Theme.stroke(g, x - 1, y - 1 + dy, x + w + 1, y + h + 1 + dy,
                active && (selected || hover) ? MOSS_LIGHT : EDGE);
        if (selected) g.fill(x + 5, y + h - 2, x + w - 5, y + h - 1, MOSS_LIGHT);
    }

    static void progressTrack(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xFFD8D3B6);
    }
}
