package cn.blockforge.generated.chunksmithchunksmithgu.gui;

import cn.blockforge.generated.chunksmithchunksmithgu.ChunkyTasks;
import cn.blockforge.generated.chunksmithchunksmithgu.CommandBuilder;
import cn.blockforge.generated.chunksmithchunksmithgu.net.Net;
import cn.blockforge.generated.chunksmithchunksmithgu.net.NetClient;
import cn.blockforge.generated.chunksmithchunksmithgu.Lang;
import cn.blockforge.generated.chunksmithchunksmithgu.PanelState;
import cn.blockforge.generated.chunksmithchunksmithgu.PrereqStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;

/** 当前维度的实地地形，以及同一坐标比例下的表单范围；不猜测服务端任务边界。 */
final class AtlasMap extends Widget {
    private static final int WIDTH = AtlasTerrain.WIDTH, HEIGHT = AtlasTerrain.HEIGHT;
    private static final int GOLD = 0xFFFFDA72, CORAL = 0xFFFF906E, MARK_SHADOW = 0xFF30261D;
    private static final int MAX_ZOOM = 6;
    private static final int WORLD_LIMIT = 30_000_000;
    private final AtlasTerrain terrain = new AtlasTerrain();
    private int zoom = 1, requestId;
    private long requestedAt;
    private boolean followTask, manual, dragging, focusChanged, canToggleCoverage, showCoverage = true;
    private double manualX, manualZ;
    private ClientLevel lastLevel;
    private Net.AtlasCoverage coverage;
    private ChunkyTasks.Position position;
    private String scanStatus = "正在读取存档区块";
    private String mapDim;
    private record Mark(int x0, int x1, int z) {}
    private record Outline(String shape, int centerX, int centerZ, int radius, int radiusZ, double inner) {}
    private Outline shown;
    private int shownLeft, shownTop, shownScale;
    private List<Mark> marks = List.of();

    AtlasMap(int x, int y) {
        super(x, y, 122, 110);
    }

    void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null) return;
        if (lastLevel != mc.level) {
            lastLevel = mc.level;
            mapDim = mc.level.dimension().location().toString();
            coverage = null;
            if (requestId != 0) {
                Net.clearAtlas();
                requestId = 0;
            }
            manual = followTask = dragging = false;
        }
        BlockPos player = mc.player.blockPosition();
        position = ChunkyTasks.position(mapDim);
        if (position == null) followTask = false;
        int cx = manual ? (int) Math.floor(manualX) : followTask && position != null ? (position.x() << 4) + 8 : player.getX();
        int cz = manual ? (int) Math.floor(manualZ) : followTask && position != null ? (position.z() << 4) + 8 : player.getZ();
        int scale = 1 << zoom;
        boolean canScan = NetClient.canScanAtlas(mc);
        canToggleCoverage = canScan;
        if (canScan && showCoverage) {
            var reply = Net.atlasCoverage;
            boolean answered = reply != null && reply.id() == requestId;
            if (answered && reply.dim().equals(mapDim) && reply.reason().isEmpty()) coverage = reply;
            long now = System.currentTimeMillis();
            int x0 = Math.floorDiv(cx, 2 * scale) * 2 * scale - WIDTH * scale / 2;
            int z0 = Math.floorDiv(cz, 2 * scale) * 2 * scale - HEIGHT * scale / 2;
            boolean covered = coverage != null && coverage.covers(mapDim, x0 >> 4, z0 >> 4,
                    (x0 + WIDTH * scale - 1) >> 4, (z0 + HEIGHT * scale - 1) >> 4);
            boolean refused = answered && !reply.reason().isEmpty();
            long delay = refused ? 15_000 : !covered && (answered || focusChanged) ? 3_500
                    : !answered ? 12_000 : position != null ? 8_000 : 25_000;
            if (!dragging && (requestId == 0 || now - requestedAt >= delay)) {
                int half = Math.min(256, Math.max(24, (WIDTH * scale + 31) / 32 + 24));
                requestId = NetClient.requestAtlas(mc, mapDim, cx >> 4, cz >> 4, half);
                requestedAt = now;
                focusChanged = false;
                answered = false;
                refused = false;
            }
            scanStatus = refused ? reply.reason() : covered ? "青绿：已存档区块"
                    : dragging ? "松开后读取存档" : !answered ? "正在读取存档区块" : "等待刷新存档区块";
        } else {
            scanStatus = canScan ? "显示存档图层" : "服务端未提供区块存档";
        }
        terrain.tick(mc.level, player.getX(), player.getZ(), cx, cz, scale, canScan && showCoverage ? coverage : null);
    }

    void close() {
        terrain.close();
        if (requestId != 0) Net.clearAtlas();
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double amount) {
        if (!contains(mx, my) || amount == 0) return false;
        zoomBy(amount > 0 ? -1 : 1);
        return true;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0 || mx < x + 5 || mx >= x + w - 5) return false;
        if (my >= y + 16 && my < y + 16 + HEIGHT && terrain.ready(Minecraft.getInstance().level)) {
            dragging = true;
            return true;
        }
        if (my >= y + 96 && my < y + h - 1 && canToggleCoverage) {
            showCoverage = !showCoverage;
            if (!showCoverage) {
                Net.clearAtlas();
                requestId = 0;
                coverage = null;
            }
            scanStatus = showCoverage ? "正在读取存档区块" : "显示存档图层";
            Button.playClick();
            return true;
        }
        if (my < y + 2 || my >= y + 14) return false;
        if (mx < x + 20) zoomBy(1);
        else if (mx >= x + w - 20) zoomBy(-1);
        else if (manual || position != null || followTask) {
            followTask = !manual && !followTask && position != null;
            manual = false;
            focusChanged = true;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (!dragging || button != 0) return false;
        if (!manual) {
            manualX = terrain.left() + WIDTH * terrain.scale() / 2;
            manualZ = terrain.top() + HEIGHT * terrain.scale() / 2;
            manual = true;
        }
        int scale = 1 << zoom;
        manualX = Math.max(-WORLD_LIMIT, Math.min(WORLD_LIMIT, manualX - dx * scale));
        manualZ = Math.max(-WORLD_LIMIT, Math.min(WORLD_LIMIT, manualZ - dy * scale));
        focusChanged = true;
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (!dragging || button != 0) return false;
        dragging = false;
        return true;
    }

    private void zoomBy(int step) {
        int next = Math.max(0, Math.min(MAX_ZOOM, zoom + step));
        if (next != zoom) focusChanged = true;
        zoom = next;
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float dt) {
        Theme.card(g, x, y, w, h);
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        mapButton(g, font, x + 5, 15, "−", zoom < MAX_ZOOM, mx, my);
        mapButton(g, font, x + 20, w - 40, Lang.t(manual || followTask ? "回到玩家" : position != null ? "定位任务" : "跟随玩家"),
                manual || position != null, mx, my);
        mapButton(g, font, x + w - 20, 15, "+", zoom > 0, mx, my);
        int left = x + 5, top = y + 16;
        Theme.stroke(g, left - 1, top - 1, left + WIDTH + 1, top + HEIGHT + 1, AtlasTheme.EDGE);
        g.fill(left, top, left + WIDTH, top + HEIGHT, 0xFFCFBDAE);

        ClientLevel level = mc.level;
        if (mc.player != null && terrain.ready(level)) {
            terrain.draw(g, left, top);
            int worldLeft = terrain.left(), worldTop = terrain.top();
            BlockPos player = mc.player.blockPosition();
            boolean matches = matchesDimension(mc, level);
            BlockPos center = matches ? formCenter(level, player) : null;
            Outline selection = outline(center);
            int scale = terrain.scale();
            if (worldLeft != shownLeft || worldTop != shownTop || scale != shownScale || !java.util.Objects.equals(shown, selection)) {
                shown = selection;
                shownLeft = worldLeft;
                shownTop = worldTop;
                shownScale = scale;
                marks = selection == null ? List.of() : border(selection, worldLeft, worldTop, scale);
            }
            if (scale <= 2) drawChunkGrid(g, left, top, worldLeft, worldTop, scale);
            for (Mark mark : marks) {
                if (mark.z + 1 < HEIGHT) g.fill(left + mark.x0, top + mark.z + 1, left + mark.x1, top + mark.z + 2, MARK_SHADOW);
            }
            for (Mark mark : marks) g.fill(left + mark.x0, top + mark.z, left + mark.x1, top + mark.z + 1, GOLD);
            if (selection != null) marker(g, left, top, Math.floorDiv(selection.centerX - worldLeft, scale),
                    Math.floorDiv(selection.centerZ - worldTop, scale), GOLD);
            marker(g, left, top, Math.floorDiv(player.getX() - worldLeft, scale),
                    Math.floorDiv(player.getZ() - worldTop, scale), 0xFFFAFFFF);
            if (position != null) {
                int px = Math.floorDiv((position.x() << 4) + 8 - worldLeft, scale);
                int pz = Math.floorDiv((position.z() << 4) + 8 - worldTop, scale);
                marker(g, left, top, px, pz, CORAL);
            }
            g.drawString(font, "N", left + WIDTH - 9, top + 3, 0xFFFFFFFF, true);
            String ruler = scale * 16 + Lang.t("格");
            g.fill(left + 3, top + HEIGHT - 3, left + 19, top + HEIGHT - 2, 0xFFF4EDDC);
            g.drawString(font, ruler, left + 3, top + HEIGHT - 12, 0xFFF4EDDC, true);
        } else {
            caption(g, font, Lang.t("正在读取地形"), top + HEIGHT / 2 - 4);
        }
        caption(g, font, Lang.t("金线：表单  橙点：任务"), y + 87);
        if (canToggleCoverage) {
            boolean over = mx >= x + 5 && mx < x + w - 5 && my >= y + 96 && my < y + h - 1;
            g.fill(x + 5, y + 96, x + w - 5, y + h - 1, over ? 0xFFCBD8B9 : 0xFFEAE2CB);
        }
        caption(g, font, Lang.t(scanStatus), y + 98);
    }

    private static void drawChunkGrid(GuiGraphics g, int left, int top, int worldLeft, int worldTop, int scale) {
        int spacing = 16 / scale;
        int color = 0x38304450;
        for (int dx = Math.floorMod(-worldLeft, 16) / scale; dx < WIDTH; dx += spacing)
            g.fill(left + dx, top, left + dx + 1, top + HEIGHT, color);
        for (int dz = Math.floorMod(-worldTop, 16) / scale; dz < HEIGHT; dz += spacing)
            g.fill(left, top + dz, left + WIDTH, top + dz + 1, color);
    }

    private void mapButton(GuiGraphics g, Font font, int x0, int width, String label, boolean enabled, int mx, int my) {
        boolean over = mx >= x0 && mx < x0 + width && my >= y + 2 && my < y + 14;
        g.fill(x0, y + 2, x0 + width, y + 14, over && enabled ? 0xFFCBD8B9 : 0xFFEAE2CB);
        g.drawString(font, label, x0 + (width - font.width(label)) / 2, y + 4,
                enabled ? AtlasTheme.INK : 0xFF817964, false);
    }

    private void caption(GuiGraphics g, Font font, String text, int ty) {
        int max = w - 10;
        if (font.width(text) > max) text = font.plainSubstrByWidth(text, max - font.width("…")) + "…";
        g.drawString(font, text, x + (w - font.width(text)) / 2, ty, AtlasTheme.INK, false);
    }

    private static boolean matchesDimension(Minecraft mc, ClientLevel level) {
        String world = PanelState.world.trim();
        if (world.equals(level.dimension().location().toString())) return true;
        // 旧式名称并不一定等于维度。只在单人主世界的默认名称下画范围。
        return !PrereqStatus.usesDimensionIds() && world.equals("world")
                && level.dimension().equals(Level.OVERWORLD) && (mc.hasSingleplayerServer() || !PrereqStatus.identified());
    }

    private static BlockPos formCenter(ClientLevel level, BlockPos player) {
        return switch (PanelState.centerMode) {
            case "coords" -> Math.abs((long) PanelState.centerX) <= 30_000_000 && Math.abs((long) PanelState.centerZ) <= 30_000_000
                    ? new BlockPos(PanelState.centerX, 0, PanelState.centerZ) : null;
            case "spawn" -> level.dimension().equals(Level.OVERWORLD) ? level.getSharedSpawnPos() : null;
            default -> player;
        };
    }

    private static Outline outline(BlockPos center) {
        if (center == null) return null;
        String shape = PanelState.shape;
        int radius = PanelState.radius;
        int radius2 = CommandBuilder.shapeHasRadius2(shape) ? PanelState.radius2 : 0;
        if (radius < 1 || radius > 1_000_000 || radius2 < 0 || radius2 > 1_000_000) return null;
        if (shape.equals("star") && (radius2 < 1 || radius2 > radius)) return null;
        return new Outline(shape, center.getX(), center.getZ(), radius,
                radius2 > 0 && !shape.equals("star") ? radius2 : radius,
                radius2 > 0 ? radius2 / (double) radius : 0.5);
    }

    private static void marker(GuiGraphics g, int left, int top, int x, int z, int color) {
        if (x < 2 || x >= WIDTH - 2 || z < 2 || z >= HEIGHT - 2) return;
        int mx = left + x, mz = top + z;
        g.fill(mx - 2, mz - 2, mx + 3, mz + 3, MARK_SHADOW);
        g.fill(mx - 1, mz - 1, mx + 2, mz + 2, color);
    }

    private static List<Mark> border(Outline o, int left, int top, int scale) {
        // 多算一圈图外像素：裁剪到地图边缘时，不会把地图边框错画成表单边线。
        int stride = WIDTH + 2;
        boolean[] mask = new boolean[stride * (HEIGHT + 2)];
        for (int z = -1; z <= HEIGHT; z++) {
            double dz = (top + (z + 0.5) * scale - o.centerZ) / o.radiusZ;
            for (int x = -1; x <= WIDTH; x++) {
                double dx = (left + (x + 0.5) * scale - o.centerX) / o.radius;
                mask[(z + 1) * stride + x + 1] = inside(o.shape, dx, dz, o.inner);
            }
        }
        List<Mark> runs = new ArrayList<>();
        for (int z = 0; z < HEIGHT; z++) {
            int row = (z + 1) * stride + 1;
            for (int x = 0; x < WIDTH; ) {
                if (!edge(mask, row + x, stride)) { x++; continue; }
                int start = x++;
                while (x < WIDTH && edge(mask, row + x, stride)) x++;
                runs.add(new Mark(start, x, z));
            }
        }
        return runs;
    }

    private static boolean edge(boolean[] mask, int i, int stride) {
        return mask[i] && (!mask[i - 1] || !mask[i + 1] || !mask[i - stride] || !mask[i + stride]);
    }

    private static boolean inside(String shape, double x, double z, double inner) {
        if (Math.abs(x) > 1 || Math.abs(z) > 1) return false;
        return switch (shape) {
            case "circle", "ellipse", "oval" -> x * x + z * z <= 1.0;
            case "diamond" -> Math.abs(x) + Math.abs(z) <= 1.0;
            case "triangle" -> 2.0 * Math.abs(x) <= z + 1.0;
            case "star" -> {
                double step = Math.PI / 5;
                double sector = (Math.atan2(z, x) + Math.PI / 2 + 2 * Math.PI) / step;
                double t = sector - Math.floor(sector);
                boolean fromOuter = ((int) sector & 1) == 0;
                double a = fromOuter ? 1.0 : inner, b = fromOuter ? inner : 1.0;
                double limit = a * b * Math.sin(step)
                        / (b * Math.sin((1.0 - t) * step) + a * Math.sin(t * step));
                yield x * x + z * z <= limit * limit;
            }
            default -> true;
        };
    }
}
