package cn.blockforge.generated.chunksmithchunksmithgu.gui;

import cn.blockforge.generated.chunksmithchunksmithgu.Lang;
import cn.blockforge.generated.chunksmithchunksmithgu.PanelState;
import cn.blockforge.generated.chunksmithchunksmithgu.Settings;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;

import java.util.Locale;

import static cn.blockforge.generated.chunksmithchunksmithgu.gui.HologramTheme.*;

/** 投影任务页：只读任务数据，不接地图或生成指令。 */
final class HologramProjection {
    private static final int CX = 330, CY = 190, R = 66, BASE = 323;
    private static final int SEGMENTS = 72;
    private static final double TAU = Math.PI * 2;

    private HologramProjection() {}

    static void draw(GuiGraphics g, long now, boolean drawerOpen) {
        Font f = Minecraft.getInstance().font;
        if (drawerOpen) {
            g.fill(23, 83, 637, 347, 0xC0091B29);
            HologramTheme.card(g, 23, 83, 614, 264);
            g.drawString(f, Lang.t("最近状态与异常"), 43, 93, SOFT, false);
            g.drawString(f, text("任务操作", "Task controls"), 430, 93, CYAN, false);
            return;
        }

        PanelState.Task task = PanelState.task;
        boolean active = task == PanelState.Task.RUNNING;
        double percent = PanelState.percent;
        boolean known = task != PanelState.Task.NONE && Double.isFinite(percent) && percent >= 0;
        double pct = known ? Math.min(percent, 100) : 0;
        int stateColor = switch (task) {
            case RUNNING -> CYAN;
            case PAUSED, STOPPED -> AMBER;
            case DONE -> GREEN;
            case NONE -> SOFT;
        };
        String status = switch (task) {
            case NONE -> text("等待生成任务", "Waiting for a task");
            case RUNNING -> text("任务运行中", "Running");
            case PAUSED -> text("已暂停", "Paused");
            case DONE -> text("已完成", "Complete");
            case STOPPED -> text("未运行 · 结果未确认", "Not running · unconfirmed");
        };

        g.drawManaged(() -> {
            Geometry lines = new Geometry(g);
            lines.projector(now, active);
            lines.progress(pct / 100.0, known, stateColor);
            lines.path(0xAD91D5E9, 59, 153, 160, 153, 184, 177, 236, 177);
            lines.path(0xAD91D5E9, 424, 164, 453, 164, 479, 144, 596, 144);
            lines.path(0xAD91D5E9, 424, 224, 451, 224, 473, 242, 596, 242);
            for (int i = 0; i < 4; i++) {
                lines.line(586 + i * 3, 106, 586 + i * 3, 102 - i * 2, 1f,
                        active || i == 0 ? stateColor : EDGE);
            }
        });
        center(g, f, Lang.t("总进度"), CX, 153, SOFT);
        String value = known ? String.format(Locale.ROOT, "%.2f", pct) : "--";
        String suffix = known ? "%" : "";
        float size = 3.15f;
        float valueWidth = f.width(value) * size;
        float left = CX - (valueWidth + (known ? f.width(suffix) + 4 : 0)) / 2f;
        scaled(g, f, value, left, 174, size, known ? INK : SOFT);
        if (known) g.drawString(f, suffix, Math.round(left + valueWidth + 4), 184, CYAN, false);
        g.fill(CX - 24, 210, CX + 24, 211, EDGE);
        dot(g, CX, 210, stateColor);
        float statusSize = Math.min(1f, 103f / Math.max(1, f.width(status)));
        scaled(g, f, status, CX - f.width(status) * statusSize / 2, 220, statusSize, stateColor);

        dot(g, 236, 177, CYAN);
        dot(g, 424, 164, CYAN);
        dot(g, 424, 224, LILAC);
        g.drawString(f, status, 579 - f.width(status), 98, stateColor, false);
        readout(g, f, 59, 163, text("已处理区块", "Processed chunks"), count(task, PanelState.processed),
                text("总计 ", "Total ") + count(task, PanelState.total));
        double rate = PanelState.rate;
        boolean hasRate = active && Double.isFinite(rate) && rate >= 0;
        String rateValue = !hasRate ? "--" : rate < 10_000 ? String.format(Locale.ROOT, "%.1f", rate)
                : Theme.fmtCount((long) rate);
        readout(g, f, 479, 154, text("当前速度", "Current speed"), rateValue, text("区块/秒", "chunks/s"));
        readout(g, f, 479, 252, text("预计剩余", "Estimated time left"), active ? time(PanelState.etaMs) : "--", "");
        center(g, f, text("区块生成投影", "CHUNK GENERATION PROJECTION"), CX, 345, SOFT);
    }

    private static void readout(GuiGraphics g, Font f, int x, int y, String label, String value, String secondary) {
        g.drawString(f, label, x, y, SOFT, false);
        scaled(g, f, value, x, y + 15, Math.min(2.1f, 116f / Math.max(1, f.width(value))), INK);
        if (!secondary.isEmpty()) g.drawString(f, secondary, x, y + 39, SOFT, false);
    }

    private static String count(PanelState.Task task, long n) {
        return task == PanelState.Task.NONE || n < 0 ? "--" : n < 10_000_000
                ? String.format(Locale.ROOT, "%,d", n) : Theme.fmtCount(n);
    }

    private static String time(long ms) {
        if (ms < 0) return "--";
        long s = ms / 1000, h = s / 3600;
        return h > 0 ? Theme.fmtDuration(ms) : String.format(Locale.ROOT, "%02d:%02d", s / 60, s % 60);
    }

    private static String text(String zh, String en) { return Lang.english() ? en : zh; }

    private static void center(GuiGraphics g, Font f, String value, int x, int y, int color) {
        g.drawString(f, value, x - f.width(value) / 2, y, color, false);
    }

    private static void dot(GuiGraphics g, int x, int y, int color) {
        g.fill(x - 1, y - 1, x + 2, y + 2, color);
    }

    private static void scaled(GuiGraphics g, Font f, String value, float x, float y, float size, int color) {
        g.pose().pushPose();
        try {
            g.pose().translate(x, y, 0);
            g.pose().scale(size, size, 1);
            g.drawString(f, value, 0, 0, color, false);
        } finally {
            g.pose().popPose();
        }
    }

    /** 用同一批次画亚像素线条与渐变光束，界面缩放后圆环仍然平滑。 */
    private static final class Geometry {
        private final Matrix4f pose;
        private final VertexConsumer buf;

        Geometry(GuiGraphics g) {
            pose = g.pose().last().pose();
            buf = g.bufferSource().getBuffer(RenderType.gui());
        }

        private void vertex(double x, double y, int color) {
            buf.vertex(pose, (float) x, (float) y, 0f).color(color).endVertex();
        }

        private void quad(double x1, double y1, double x2, double y2, double x3, double y3, double x4, double y4,
                          int from, int to) {
            vertex(x1, y1, from);
            vertex(x2, y2, from);
            vertex(x3, y3, to);
            vertex(x4, y4, to);
        }

        void line(double x, double y, double ex, double ey, float width, int c) {
            double length = Math.hypot(ex - x, ey - y);
            if (length < 0.001) return;
            double nx = (ey - y) * width / (2 * length);
            double ny = (x - ex) * width / (2 * length);
            quad(x + nx, y + ny, x - nx, y - ny, ex - nx, ey - ny, ex + nx, ey + ny, c, c);
        }

        void path(int color, int... points) {
            for (int i = 2; i < points.length; i += 2) {
                line(points[i - 2], points[i - 1], points[i], points[i + 1], 0.8f, color);
            }
        }

        void arc(int cx, int cy, double rx, double ry, double start, double end, int steps, float width, int c) {
            double x = cx + rx * Math.sin(start), y = cy - ry * Math.cos(start);
            for (int i = 1; i <= steps; i++) {
                double a = start + (end - start) * i / steps;
                double ex = cx + rx * Math.sin(a), ey = cy - ry * Math.cos(a);
                line(x, y, ex, ey, width, c);
                x = ex;
                y = ey;
            }
        }

        void progress(double fraction, boolean known, int stateColor) {
            arc(CX, CY, R + 12, R + 12, 0, TAU, 96, 0.9f, 0x708CD8F0);
            arc(CX, CY, R - 6, R - 6, 0, TAU, 80, 0.65f, 0x4883B6DF);
            double step = TAU / SEGMENTS;
            double finish = fraction * TAU;
            for (int i = 0; i < SEGMENTS; i++) {
                double start = i * step, end = start + step * 0.72;
                arc(CX, CY, R, R, start, end, 1, 2f, 0x5780A6CB);
                if (finish > start) {
                    double stop = Math.min(finish, end);
                    int color = i < SEGMENTS / 2 ? CYAN : LILAC;
                    arc(CX, CY, R, R, start, stop, 1, 5f, color & 0x20FFFFFF);
                    arc(CX, CY, R, R, start, stop, 1, 2.6f, color);
                }
                double s = Math.sin(start), c = Math.cos(start);
                int inner = R + (i % 6 == 0 ? 5 : 8);
                line(CX + inner * s, CY - inner * c, CX + (R + 11) * s, CY - (R + 11) * c,
                        0.7f, i % 6 == 0 ? 0xA4A6D7EC : 0x667EABC8);
            }
            if (Settings.decorations) {
                for (int quarter = 0; quarter < 4; quarter++) {
                    double start = quarter * TAU / 4;
                    arc(CX, CY, R + 19, R + 19, start + 0.24, start + 1.31, 18, 0.8f, 0x617AB8D7);
                    arc(CX, CY, R + 24, R + 24, start + 0.36, start + 1.18, 14, 0.6f, 0x3C7AB8D7);
                    double x = CX + (R + 19) * Math.sin(start + TAU / 8);
                    double y = CY - (R + 19) * Math.cos(start + TAU / 8);
                    line(x - 1.5, y, x + 1.5, y, 2.5f, 0xA5A1E6FB);
                }
            }
            if (known && fraction > 0) {
                double x = CX + R * Math.sin(finish), y = CY - R * Math.cos(finish);
                line(x - 3, y, x + 3, y, 6, stateColor & 0x40FFFFFF);
                line(x - 1.4, y, x + 1.4, y, 2.8f, INK);
            }
        }

        void projector(long now, boolean running) {
            int strength = running ? 0x5874D6F2 : 0x3374D6F2;
            quad(CX - 10, BASE, CX + 10, BASE, CX + 59, CY + 52, CX - 59, CY + 52,
                    strength, 0x0774D6F2);
            line(CX - 61, CY + 53, CX - 11, BASE, 0.7f, 0x558BE0FA);
            line(CX + 61, CY + 53, CX + 11, BASE, 0.7f, 0x558BE0FA);
            for (int i = 0; i < 4; i++) {
                arc(CX, BASE, 18 + i * 14, 3 + i * 3, 0, TAU, 60, 0.75f, 0x718ACDE6);
            }
            for (int i = 0; i < 3; i++) {
                line(CX - (11 - i * 3), BASE, CX + (11 - i * 3), BASE,
                        7 - i * 2, i == 2 ? CYAN : 0x5798E7F8);
            }
            if (!Settings.particles || !running) return;
            for (int i = 0; i < 16; i++) {
                double p = ((now % 3200L) / 3200.0 + i / 16.0) % 1;
                double y = BASE - 3 - 79 * p;
                double x = CX + Math.sin(i * 2.37 + p * 2.5) * (7 + p * 39);
                int opacity = (int) (Math.sin(p * Math.PI) * 142);
                int color = opacity << 24 | 0xA1ECFF;
                double size = (i % 3 == 0) ? 2.2 : 1.1;
                line(x - size, y, x + size, y, 0.8f, color);
                if (i % 3 == 0) line(x, y - size, x, y + size, 0.8f, color);
            }
        }
    }
}
