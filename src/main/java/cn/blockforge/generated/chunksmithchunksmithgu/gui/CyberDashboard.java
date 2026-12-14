package cn.blockforge.generated.chunksmithchunksmithgu.gui;

import cn.blockforge.generated.chunksmithchunksmithgu.ChunkyTasks;
import cn.blockforge.generated.chunksmithchunksmithgu.Lang;
import cn.blockforge.generated.chunksmithchunksmithgu.PanelState;
import cn.blockforge.generated.chunksmithchunksmithgu.PrereqStatus;
import cn.blockforge.generated.chunksmithchunksmithgu.SpeedHistory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.List;
import java.util.Locale;

import static cn.blockforge.generated.chunksmithchunksmithgu.gui.CyberTheme.*;

/** 任务页的仪表读数。按钮仍由 PanelScreen 管理，沿用原有确认流程。 */
final class CyberDashboard {
    private static final int LEFT = 24, LEFT_W = 423;
    private static final int CONTROL = 458, CONTROL_W = 178;
    private static final int PLOT_X = 159, PLOT_Y = 221, PLOT_W = 273, PLOT_H = 55;

    private CyberDashboard() {}

    static void draw(GuiGraphics g, long now) {
        Font f = Minecraft.getInstance().font;
        card(g, LEFT, 77, LEFT_W, 106);
        card(g, LEFT, 191, LEFT_W, 105);
        card(g, LEFT, 304, LEFT_W, 57);
        card(g, CONTROL, 77, CONTROL_W, 284);
        heading(g, f, LEFT + 12, 86, "01", "总进度", "Total progress");
        heading(g, f, LEFT + 12, 200, "02", "生成速度", "Generation speed");
        heading(g, f, CONTROL + 11, 86, "03", "任务控制", "Task controls");
        heading(g, f, LEFT + 12, 310, "04", "最近状态与异常", "Latest status and issues");
        String issues = text("异常 ", "Errors ") + PanelState.errors + text(" · 警告 ", " · Warnings ") + PanelState.warnings;
        int issuesColor = PanelState.errors > 0 ? RED : PanelState.warnings > 0 ? AMBER : SOFT;
        g.drawString(f, issues, LEFT + LEFT_W - 12 - f.width(issues), 310, issuesColor, false);
        g.fill(CONTROL + 11, 264, CONTROL + CONTROL_W - 11, 265, EDGE);
        drawProgress(g, f);
        drawSpeed(g, f, now);
    }

    private static void heading(GuiGraphics g, Font f, int x, int y, String number, String zh, String en) {
        g.drawString(f, number, x, y, LILAC, false);
        g.fill(x + 18, y - 1, x + 19, y + 9, EDGE);
        g.drawString(f, text(zh, en), x + 25, y, INK, false);
    }

    private static String text(String zh, String en) { return Lang.english() ? en : zh; }

    private static void drawProgress(GuiGraphics g, Font f) {
        PanelState.Task task = PanelState.task;
        boolean known = Double.isFinite(PanelState.percent) && PanelState.percent >= 0;
        double pct = known ? Math.min(100, PanelState.percent) : 0;
        String status = switch (task) {
            case NONE -> text("空闲", "Idle");
            case RUNNING -> text("任务运行中", "Running");
            case PAUSED -> text("已暂停", "Paused");
            case DONE -> text("已完成", "Complete");
            case STOPPED -> text("未在运行 · 结果未确认", "Not running · unconfirmed");
        };
        int stateColor = switch (task) {
            case RUNNING -> MINT;
            case PAUSED, STOPPED -> AMBER;
            case DONE -> GREEN;
            case NONE -> SOFT;
        };
        int badgeW = f.width(status) + 23;
        int badgeX = LEFT + LEFT_W - 12 - badgeW;
        box(g, badgeX, 83, badgeW, 15, 3, task == PanelState.Task.RUNNING ? 0xFF193135 : SLOT, EDGE);
        g.fill(badgeX + 6, 89, badgeX + 9, 92, stateColor);
        g.drawString(f, status, badgeX + 14, 87, stateColor, false);

        String percent = known ? String.format(Locale.ROOT, "%.2f", pct) : "--";
        scaled(g, f, percent, 36, 104, 3.5f, known ? MINT : MUTED);
        if (known) scaled(g, f, "%", 41 + Math.round(f.width(percent) * 3.5f), 114, 1.65f, TEAL);
        g.fill(264, 105, 265, 138, EDGE);
        g.drawString(f, text("已处理区块", "Processed chunks"), 276, 105, SOFT, false);
        String processed = count(PanelState.processed), total = " / " + count(PanelState.total);
        scaled(g, f, processed, 276, 119, 1.45f, INK);
        g.drawString(f, total, 276 + Math.round(f.width(processed) * 1.45f), 123, SOFT, false);

        int x = 36, y = 147, step = 10, segments = 40;
        int filled = (int) Math.floor(pct * segments / 100);
        g.drawManaged(() -> {
            for (int i = 0; i < segments; i++) {
                int px = x + i * step;
                int color = i < filled ? (i == filled - 1 ? MINT : TEAL) : EDGE;
                for (int row = 0; row < 9; row++) {
                    int slant = (8 - row) / 3;
                    g.fill(px + slant, y + row, px + slant + 6, y + row + 1, color);
                }
            }
        });
        for (int i = 0; i <= 4; i++) {
            int tx = x + i * 99;
            String tick = (25 * i) + "%";
            g.fill(tx, 159, tx + 1, 162, EDGE);
            int offset = i == 0 ? 0 : i == 4 ? f.width(tick) : f.width(tick) / 2;
            g.drawString(f, tick, tx - offset, 165, SOFT, false);
        }
    }

    private static String count(long n) {
        if (n < 0) return "--";
        return n <= 9_999_999 ? String.format(Locale.ROOT, "%,d", n) : Theme.fmtCount(n);
    }

    private static void drawSpeed(GuiGraphics g, Font f, long now) {
        SpeedHistory history = PrereqStatus.usesDimensionIds() ? ChunkyTasks.speedHistory(PanelState.world) : PanelState.speedHistory;
        SpeedHistory.Sample latest = history == null ? null : history.latest();
        boolean frozen = PanelState.task != PanelState.Task.RUNNING;
        long end = frozen && latest != null ? latest.time() : now;
        long start = end - SpeedHistory.WINDOW_MS;
        List<SpeedHistory.Sample> samples = history == null ? List.of() : history.samples();
        SpeedHistory.Scale scale = history == null ? SpeedHistory.EMPTY_SCALE : history.scale(start, end);
        if (scale.offScale(scale.peak())) {
            String peak = text("▲ 超出刻度 · 峰值 ", "▲ Off scale · peak ") + speedValue(scale.peak());
            g.drawString(f, peak, PLOT_X + PLOT_W - f.width(peak), 200, AMBER, false);
        }

        g.drawString(f, frozen ? text("最近读数", "Last reading") : text("当前", "Current"), 36, 218, SOFT, false);
        double rate = !frozen ? PanelState.rate : latest != null ? latest.rate() : PanelState.rate;
        boolean validRate = rate >= 0 && Double.isFinite(rate);
        String value = validRate ? speedValue(rate) : "--";
        scaled(g, f, value, 36, 232, 2.1f, validRate ? MINT : MUTED);
        g.drawString(f, text("区块/秒", "chunks/s"), 36, 253, SOFT, false);
        g.fill(124, 218, 125, 286, EDGE);
        g.fill(36, 273, 42, 275, TEAL);
        g.drawString(f, text("近一分钟", "Last minute"), 46, 270, SOFT, false);

        for (int i = 0; i <= 4; i++) {
            int px = PLOT_X + PLOT_W * i / 4;
            g.fill(px, PLOT_Y, px + 1, PLOT_Y + PLOT_H + 1, EDGE);
            String time = i == 4 ? (frozen && latest != null ? text("末次", "Last") : text("现在", "Now")) : "-" + (60 - i * 15) + "s";
            g.drawString(f, time, px - (i == 0 ? 0 : i == 4 ? f.width(time) : f.width(time) / 2), 282, SOFT, false);
        }
        for (int i = 0; i <= 2; i++) {
            int py = PLOT_Y + PLOT_H * i / 2;
            g.fill(PLOT_X, py, PLOT_X + PLOT_W + 1, py + 1, EDGE);
            long tick = (long) (scale.top() * ((2 - i) / 2.0));
            String mark = tick < 10_000 ? count(tick) : Theme.fmtCount(tick);
            if (f.width(mark) <= 30) g.drawString(f, mark, PLOT_X - 4 - f.width(mark), py - 4, SOFT, false);
        }
        if (latest == null || latest.time() < start || latest.time() > end) {
            String empty = text("暂无速度样本", "Waiting for speed samples");
            g.drawString(f, empty, PLOT_X + (PLOT_W - f.width(empty)) / 2, PLOT_Y + 24, SOFT, false);
            return;
        }
        g.drawManaged(() -> drawSamples(g, samples, start, end, scale));
    }

    private static String speedValue(double rate) {
        return rate < 10_000 ? String.format(Locale.ROOT, "%.1f", rate) : Theme.fmtCount((long) rate);
    }

    private static void drawSamples(GuiGraphics g, List<SpeedHistory.Sample> samples, long start, long end, SpeedHistory.Scale scale) {
        int prevX = -1, prevY = 0, prevSegment = 0;
        boolean prevOffScale = false;
        for (var sample : samples) {
            if (sample.time() < start || sample.time() > end) continue;
            int x = PLOT_X + (int) ((sample.time() - start) * PLOT_W / SpeedHistory.WINDOW_MS);
            int bottom = PLOT_Y + PLOT_H;
            int y = bottom - (int) Math.round(scale.height(sample.rate()) * PLOT_H);
            boolean offScale = scale.offScale(sample.rate());
            // 两个超出刻度的点之间不画假平顶；只标出实际收到尖峰的位置。
            if (prevX >= 0 && sample.segment() == prevSegment && !(prevOffScale && offScale)) {
                int dx = Math.max(1, x - prevX);
                int lastY = prevY;
                for (int col = 0; col < dx; col++) {
                    int xx = prevX + col;
                    int lineY = prevY + (int) Math.round((y - prevY) * (col + 1.0) / dx);
                    if (lineY < bottom) g.fill(xx, lineY, xx + 1, bottom, 0x2A49D8CD);
                    g.fill(xx, Math.min(lastY, lineY), xx + 1, Math.max(lastY, lineY) + 1, TEAL);
                    lastY = lineY;
                }
            }
            if (!offScale) g.fill(x, y, x + 1, y + 1, MINT);
            prevX = x;
            prevY = y;
            prevSegment = sample.segment();
            prevOffScale = offScale;
        }
        if (prevX >= 0 && !prevOffScale) g.fill(prevX - 1, prevY - 1, prevX + 2, prevY + 2, MINT);
        for (var sample : samples) {
            if (sample.time() < start || sample.time() > end || !scale.offScale(sample.rate())) continue;
            int x = PLOT_X + (int) ((sample.time() - start) * PLOT_W / SpeedHistory.WINDOW_MS);
            for (int row = 0; row < 3; row++) {
                g.fill(Math.max(PLOT_X, x - row), PLOT_Y + row,
                        Math.min(PLOT_X + PLOT_W, x + row) + 1, PLOT_Y + row + 1, AMBER);
            }
        }
    }

    private static void scaled(GuiGraphics g, Font f, String value, int x, int y, float size, int color) {
        g.pose().pushPose();
        try {
            g.pose().translate(x, y, 0);
            g.pose().scale(size, size, 1f);
            g.drawString(f, value, 0, 0, color, false);
        } finally {
            g.pose().popPose();
        }
    }
}
