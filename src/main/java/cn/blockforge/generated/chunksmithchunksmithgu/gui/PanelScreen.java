package cn.blockforge.generated.chunksmithchunksmithgu.gui;

import cn.blockforge.generated.chunksmithchunksmithgu.ChunkSmithGuiMod;
import cn.blockforge.generated.chunksmithchunksmithgu.ChunkSmithGuiPaths;
import cn.blockforge.generated.chunksmithchunksmithgu.ClientKeys;
import cn.blockforge.generated.chunksmithchunksmithgu.CommandBuilder;
import cn.blockforge.generated.chunksmithchunksmithgu.CommandRunner;
import cn.blockforge.generated.chunksmithchunksmithgu.DimensionTasks;
import cn.blockforge.generated.chunksmithchunksmithgu.Lang;
import cn.blockforge.generated.chunksmithchunksmithgu.PanelState;
import cn.blockforge.generated.chunksmithchunksmithgu.PanelStyle;
import cn.blockforge.generated.chunksmithchunksmithgu.PrereqStatus;
import cn.blockforge.generated.chunksmithchunksmithgu.Settings;
import cn.blockforge.generated.chunksmithchunksmithgu.net.NetClient;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 主面板：参考图的“木质边框 + 羊皮纸 + 左侧进度卡片 + 右侧按钮列 + 底部界面大小”布局。
 *
 * 所有控件按固定的虚拟分辨率 {@link #VW}x{@link #VH} 摆放，渲染时整体缩放并居中；
 * 鼠标坐标再反算回虚拟坐标，所以底部滑条调大小后，点击位置依然对得上。
 * 事件全部手动路由（面板没有用原版 AbstractWidget），命中的控件返回 true 即吞掉事件。
 */
public class PanelScreen extends Screen {

    public enum Tab { GENERATE, TASK, TRIM, HEAT, LOG, CONFIG }

    private static final Tab[] TABS = Tab.values();
    private static final String[] TAB_LABEL = {"生成", "任务", "清理", "热力图", "日志", "配置"};
    private static final String[] TAB_TITLE = {"生成设置", "生成进度", "清理区块", "热力图", "运行日志", "面板配置"};

    /** 虚拟设计分辨率：面板按这套坐标画，再整体缩放到屏幕。 */
    public static final int VW = 660;
    public static final int VH = 400;

    private static final List<String> SHAPES = CommandBuilder.SHAPES;
    private static final List<String> SHAPE_NAMES = List.of("方形", "圆形", "菱形", "三角形", "星形", "椭圆", "矩形");
    private PrereqStatus.Backend shownBackend;
    private String shownRoot;
    private Set<String> shownCommands;
    private Widget.Button startButton;
    private final Map<String, Widget.Button> taskButtons = new LinkedHashMap<>();
    private static final List<String> CENTERS = List.of("here", "spawn", "coords");
    private static final List<String> CENTER_NAMES = List.of("当前位置", "世界出生点", "指定坐标");
    private static final String[] LOG_FILTER_NAMES = {"全部", "仅警告/错误", "仅指令"};

    // ---------- 变换（虚拟坐标 <-> 屏幕坐标） ----------
    private double scale = 1.0;
    private int ox, oy;

    // ---------- 控件 ----------
    private final List<Widget> chrome = new ArrayList<>();   // 标签条 + 底栏，切页时不动
    private final List<Widget> widgets = new ArrayList<>();  // 当前页内容
    private Widget focus;

    private Tab tab = Tab.GENERATE;

    // 生成页
    private Widget.TextArea previewTa;
    /**
     * 手动编辑过的预览行；null = 跟随表单自动生成。
     * 存在面板实例上而不是 TextArea 上，切到别的标签页再回来（包括任务页的“开始生成”）
     * 执行的都是同一套命令，不会静默回退成自动预览。
     */
    private List<String> manualPreviewLines = null;
    /** 上次“手动预览模式”发出指令的时间：连点保护用。 */
    private long lastManualSendMs = 0;
    private Widget.Label previewLb;
    private Widget.Button restoreBtn;
    private Widget.Label savedTaskHint;
    private Widget.Button resumeSavedBtn, replaceSavedBtn;
    private CommandRunner.StartNotice shownStartNotice;

    // 任务页
    private Widget.ScrollText taskStatus;
    private AtlasMap atlasMap;
    private boolean hologramDrawer;
    private Widget.Button hologramQuickAction;

    @Override
    public void tick() {
        super.tick();
        if (atlasMap != null) atlasMap.tick(Minecraft.getInstance());
    }

    @Override
    public void removed() {
        CommandRunner.cancelReplacementOnClose();
        CommandRunner.clearStartNotice();
        CommandRunner.clearCancelRequest();
        closeAtlasMap();
        super.removed();
    }

    private void closeAtlasMap() {
        if (atlasMap != null) {
            atlasMap.close();
            atlasMap = null;
        }
    }

    // 清理页
    private Widget.ScrollText trimTa;
    private Widget.Toggle trimConfirmToggle;
    private Widget.Button trimRunBtn;

    // 热力图页
    private Widget.HeatCanvas canvas;
    private Widget.Button heatPullBtn;
    private final List<String> dims = new ArrayList<>();
    private final List<String> dimNames = new ArrayList<>();
    private String heatDim = "minecraft:overworld";
    private int heatHalf = 128;
    private Widget.Label heatHalfLb;
    /** 上次握手回传的世界列表引用；变了就说明要重建维度下拉。 */
    private List<String> shownWorlds = null;

    // 日志页
    private Widget.ScrollText logTa;
    private int logFilter = 0;

    // 配置页
    private Widget.ScrollText setsTa;
    private Widget.Label refreshLb;
    private Widget.Label heatRadiusLb;

    // 底栏
    private Widget.Slider scaleSlider;
    private Widget.Label scaleInfoLb;
    private Widget.Button playPauseBtn;
    private Widget.Label playPauseHint;
    private int pendingPercent = 100;

    // 提示条
    private String toastMsg = null;
    private long toastUntil = 0;

    private long lastFrameMs = System.currentTimeMillis();
    private float dt = 0.05f;
    private long lastAutoRefreshMs = 0;
    /** 面板刚打开时，用来问几次“到底有没有任务在跑”（前置会自己续跑上次的任务）。 */
    private int probeBudget = 0;
    private long nextProbeMs = 0;
    /** 列表控件的增量刷新依据：只有对应版本变了才重建行。 */
    private int shownLogVersion = -1;
    private int shownSetsVersion = -1;
    /** 任务状态行的内容签名（P2-11）：不变就不重建行列表。 */
    private long shownTaskSig = 0L;
    /** 上一次看到的任务状态，用来在“转为完成”的那一帧触发边缘爆闪。 */
    private PanelState.Task lastTask = PanelState.Task.NONE;
    /** 复用 SimpleDateFormat（原来是每帧 new 一个）。 */
    private static final java.text.SimpleDateFormat HHMMSS = new java.text.SimpleDateFormat("HH:mm:ss");

    public PanelScreen() {
        super(Component.literal(Lang.t(ChunkSmithGuiMod.MOD_NAME)));
    }

    @Override
    protected void init() {
        pendingPercent = Settings.uiScalePercent;
        heatHalf = Settings.heatmapRadius;
        computeTransform();
        PanelState.warmUpSets();   // 把上次的 /cs set 备份历史读回内存（回滚跨重启可用）
        PrereqStatus.refreshTree();
        NetClient.requestHandshake();
        shownBackend = PrereqStatus.backend;
        shownRoot = PrereqStatus.rootCommand;
        shownCommands = PrereqStatus.visibleCommands();
        DimensionTasks.select(PanelState.world);
        lastTask = PanelState.task;
        GuiParticles.clear();
        buildChrome();
        buildTab();
        // 前置会“续跑”上次没跑完的任务，刚进游戏时它已经在跑了；面板得主动问几次才知道
        probeBudget = 4;
        nextProbeMs = 0;
        lastAutoRefreshMs = 0;
    }

    /** 输入框/文本区是否处于编辑状态——ClientKeys 靠它决定 P 键要不要关面板。 */
    public boolean isInputFocused() {
        return focus != null && focus.isEditing();
    }

    @Override
    public boolean isPauseScreen() {
        return false;   // 后台正在生成时别把游戏暂停了
    }

    // ==================== 变换 ====================

    private void computeTransform() {
        double fit = Math.min((width - 8) / (double) VW, (height - 8) / (double) VH);
        fit = Math.max(0.35, fit);
        double want = Math.max(0.4, pendingPercent / 100.0);
        scale = Math.min(want, fit);
        ox = (int) Math.round((width - VW * scale) / 2.0);
        oy = (int) Math.round((height - VH * scale) / 2.0);
        // 控件开裁剪时要按这套变换换算，否则裁剪框会落错位置
        Widget.VIEW_OX = ox;
        Widget.VIEW_OY = oy;
        Widget.VIEW_SCALE = scale;
    }

    private boolean inside(double vx, double vy) {
        return vx >= 0 && vy >= 0 && vx < VW && vy < VH;
    }

    // ==================== 渲染 ====================

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        long now = System.currentTimeMillis();
        dt = Math.max(0.001f, Math.min(0.1f, (now - lastFrameMs) / 1000f));
        lastFrameMs = now;

        this.renderBackground(g, mouseX, mouseY, partialTick);
        computeTransform();
        double vx = (mouseX - ox) / scale;
        double vy = (mouseY - oy) / scale;

        boolean backendChanged = shownBackend != PrereqStatus.backend || !java.util.Objects.equals(shownRoot, PrereqStatus.rootCommand);
        if (backendChanged || !shownCommands.equals(PrereqStatus.visibleCommands())) {
            shownBackend = PrereqStatus.backend;
            shownRoot = PrereqStatus.rootCommand;
            shownCommands = PrereqStatus.visibleCommands();
            PanelState.trimConfirmed = false;
            if (backendChanged) {
                manualPreviewLines = null;
                CommandRunner.clearStartNotice();
            }
            DimensionTasks.select(PanelState.world);
            probeBudget = 4;
            nextProbeMs = 0;
            buildTab();
        }
        updateDynamic();
        maybeAutoRefresh(now);

        // pushPose/popPose 用 try/finally 配对：任何一个控件绘制抛异常都不会让姿势栈失衡，
        // 否则后续整个游戏界面的变换都会错位。
        g.pose().pushPose();
        try {
            g.pose().translate(ox, oy, 0);
            g.pose().scale((float) scale, (float) scale, 1f);

            Theme.drawPanel(g, 0, 0, VW, VH, now);
            if (Theme.hologram()) HologramTheme.header(g, VW, TAB_TITLE[tab.ordinal()]);
            else if (Theme.cyber()) CyberTheme.header(g, VW, tab.ordinal() + 1, TABS.length, TAB_TITLE[tab.ordinal()]);
            else Theme.drawTitlePlate(g, VW / 2, 0, TAB_TITLE[tab.ordinal()]);
            if (Theme.atlas()) drawAtlasHeader(g);
            drawStatusStrip(g);
            if (Theme.cyber() && tab == Tab.TASK) CyberDashboard.draw(g, now);
            boolean projection = Theme.hologram() && tab == Tab.TASK;
            if (projection) HologramProjection.draw(g, now, hologramDrawer);

            for (Widget w : chrome) if (w.visible) w.render(g, (int) vx, (int) vy, dt);
            for (Widget w : widgets) if (w.visible) w.render(g, (int) vx, (int) vy, dt);

            if (!projection) drawPanelExtras(g, now);

            if (Settings.particles && !Theme.hologram()) {
                GuiParticles.tickRender(g, 0, 0, VW, VH, PanelState.task == PanelState.Task.RUNNING, Theme.cyber(), now);
            } else {
                GuiParticles.clear();
            }
            drawToast(g, now);
        } finally {
            g.pose().popPose();
        }
    }

    /**
     * （报告 P1-10）原版 renderBackground 每帧对整个屏幕做多档半透明铺满 + 背景暗化，
     * 面板本身是不透明的木框+羊皮纸，背景只露出四周一圈——直接改成一档深色半透明填充，
     * 视觉几乎无差别，每帧少几十次整屏 fill 和一套模糊。
     */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, this.width, this.height, Theme.hologram() ? 0x25081120 : 0x90000000);
    }

    /**
     * 面板开着时的进度轮询：
     *  - 任务在跑：按设置里的间隔问进度；
     *  - 本地以为没任务：刚打开面板时补问几次，看看前置是不是自己续跑了任务。
     */
    private void maybeAutoRefresh(long now) {
        int sec = Settings.progressRefreshSec;
        if (DimensionTasks.hasRunning()) {
            if (sec <= 0 || !PrereqStatus.supports("progress")) return;
            if (now - lastAutoRefreshMs < sec * 1000L) return;
            lastAutoRefreshMs = now;
            CommandRunner.sendQuiet(cs() + " progress");   // 自动轮询不进日志，免得刷屏
            return;
        }
        if (sec <= 0 || probeBudget <= 0 || !PrereqStatus.supports("progress")) return;
        if (now < nextProbeMs) return;
        probeBudget--;
        nextProbeMs = now + 2000;
        CommandRunner.sendQuiet(cs() + " progress");
    }

    private void drawAtlasHeader(GuiGraphics g) {
        Font f = Minecraft.getInstance().font;
        String page = "0" + (tab.ordinal() + 1) + " / 0" + TABS.length;
        AtlasTheme.mapIcon(g, 24, 13);
        g.drawString(f, Lang.t("群系地图册"), 43, 17, AtlasTheme.SOFT, false);
        g.drawString(f, page, VW - 24 - f.width(page), 17, AtlasTheme.SOFT, false);
    }

    /** 标签条下方的一行前置状态：就绪绿色、缺失红色、版本不符橙色。 */
    private void drawStatusStrip(GuiGraphics g) {
        Font f = Minecraft.getInstance().font;
        String s;
        int color;
        if (!PrereqStatus.identified()) {
            s = Lang.t(switch (PrereqStatus.backend) {
                case CONFLICT -> "同时检测到 Chunksmith 和 Chunky，请只保留一种";
                case NONE -> "未安装预生成前置，请安装 Chunksmith 或 Chunky";
                default -> "未识别到预生成指令：请检查服务端前置和账号权限";
            });
            color = Theme.WARN;
        } else {
            boolean ready = PrereqStatus.perm == PrereqStatus.Perm.OPERATOR;
            s = PrereqStatus.modeName() + " · " + Lang.t(ready ? "就绪" : "无管理指令权限");
            color = ready ? Theme.OK : Theme.WARN;
        }
        g.drawString(f, fits(f, s, VW - 48), 24, 62, Theme.themed(color), false);
    }

    /** 一行放不下就截断加省略号（英文文案比中文长，长句会顶到面板外面去）。 */
    private static String fits(Font f, String s, int maxW) {
        if (s == null || f.width(s) <= maxW) return s;
        String cut = s;
        while (cut.length() > 4 && f.width(cut + "…") > maxW) cut = cut.substring(0, cut.length() - 1);
        return cut + "…";
    }

    /** 底栏右侧的实时信息 + 缩放说明。 */
    private void drawPanelExtras(GuiGraphics g, long now) {
        Font f = Minecraft.getInstance().font;
        Minecraft mc = Minecraft.getInstance();
        int by = VH - 30;

        double fit = Math.max(0.35, Math.min((width - 8) / (double) VW, (height - 8) / (double) VH));
        double real = Math.min(Math.max(0.4, pendingPercent / 100.0), fit);
        if (scaleInfoLb != null) {
            scaleInfoLb.text = Math.round(real * 100) + "%·"
                    + Math.round(VW * real) + "×" + Math.round(VH * real);
        }

        long usedMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024L * 1024L);
        // FPS/内存文本放在缩放信息文本（约到 x=350）之后、按钮组（x=528）之前，大缩放下也不重叠
        int footerColor = Theme.atlas() ? AtlasTheme.SOFT : Theme.themed(Theme.INK_SOFT);
        if (Theme.cyber()) {
            String style = Lang.t(Settings.panelStyle.label());
            g.drawString(f, style, 516 - f.width(style), by + 4, CyberTheme.LILAC, false);
        } else {
            g.drawString(f, "FPS " + mc.getFps(), 392, by + 4, footerColor, false);
            g.drawString(f, Lang.t("内存") + " " + usedMb + "MB", 448, by + 4, footerColor, false);
        }
    }

    private void drawToast(GuiGraphics g, long now) {
        if (toastMsg == null) return;
        if (now > toastUntil) { toastMsg = null; return; }
        Font f = Minecraft.getInstance().font;
        int alpha = (int) (210 * Math.min(1.0, (toastUntil - now) / 600.0));
        alpha = Math.max(50, alpha);
        int bg = (alpha << 24) | (Theme.hologram() ? 0x091B29 : Theme.cyber() ? 0x191827 : 0x2E1C0E);
        String msg = Lang.t(toastMsg);
        // 英文比中文长一大截，一句话常常比面板还宽；超宽就折行，别画到面板外面去
        List<String> rows = Widget.wrap(f, msg, VW - 90);
        int lineH = 11;
        int tw = 0;
        for (String r : rows) tw = Math.max(tw, f.width(r));
        int w = tw + 18;
        int h = rows.size() * lineH + 8;
        int x = (VW - w) / 2, y = VH - 58 - (h - 18);
        g.fill(x, y, x + w, y + h, bg);
        Theme.stroke(g, x, y, x + w, y + h, Theme.accent());
        for (int i = 0; i < rows.size(); i++) {
            g.drawString(f, rows.get(i), x + 9, y + 5 + i * lineH, Theme.themed(Theme.TEXT_LIGHT), false);
        }
    }

    private void toast(String msg) {
        toastMsg = msg;
        toastUntil = System.currentTimeMillis() + 2400;
    }

    // ==================== 事件路由 ====================

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        computeTransform();
        double vx = (mx - ox) / scale, vy = (my - oy) / scale;
        if (!inside(vx, vy)) return false;
        boolean hit = routeClick(vx, vy, button);
        if (!hit) clearWidgetFocus();
        return hit;
    }

    private boolean routeClick(double vx, double vy, int button) {
        int n = widgets.size();
        for (int i = n - 1; i >= 0; i--) {
            Widget w = widgets.get(i);
            if (w.active && w.visible && w.mouseClicked(vx, vy, button)) { focusOn(w); return true; }
        }
        n = chrome.size();
        for (int i = n - 1; i >= 0; i--) {
            Widget w = chrome.get(i);
            if (w.active && w.visible && w.mouseClicked(vx, vy, button)) { focusOn(w); return true; }
        }
        return false;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        computeTransform();
        double vx = (mx - ox) / scale, vy = (my - oy) / scale;
        for (Widget w : widgets) if (w.mouseReleased(vx, vy, button)) return true;
        for (Widget w : chrome) if (w.mouseReleased(vx, vy, button)) return true;
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        computeTransform();
        double vx = (mx - ox) / scale, vy = (my - oy) / scale;
        for (Widget w : widgets) if (w.mouseDragged(vx, vy, button, dx / scale, dy / scale)) return true;
        for (Widget w : chrome) if (w.mouseDragged(vx, vy, button, dx / scale, dy / scale)) return true;
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double horizontalAmount, double amount) {
        computeTransform();
        double vx = (mx - ox) / scale, vy = (my - oy) / scale;
        for (Widget w : widgets) if (w.active && w.visible && w.mouseScrolled(vx, vy, amount)) return true;
        for (Widget w : chrome) if (w.active && w.visible && w.mouseScrolled(vx, vy, amount)) return true;
        return super.mouseScrolled(mx, my, horizontalAmount, amount);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        // （报告 P1-3）控件自己退出编辑（文本区按 Esc 结束单行编辑等）后，
        // focus 还指着它。不清理的话下面的"一律吞掉"会吃掉所有后续按键，键盘像卡死。
        if (focus != null && !focus.isEditing()) clearWidgetFocus();
        if (focus != null) {
            if (focus.keyPressed(key, scan, mods)) return true;
            if (key == GLFW.GLFW_KEY_ESCAPE) { clearWidgetFocus(); return true; }
            // 输入框聚焦时其它按键一律吞掉：原版 Screen 会拿 E 去开背包并顺手 onClose()，
            // 那会让用户在世界名里打字母 E 时面板直接消失、输入丢失。
            return true;
        }
        if (ClientKeys.TOGGLE.matches(key, scan)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean charTyped(char ch, int mods) {
        if (focus != null && focus.charTyped(ch, mods)) return true;
        return super.charTyped(ch, mods);
    }

    private void focusOn(Widget w) {
        Widget target = (w != null && w.wantsFocus()) ? w : null;
        if (focus == target) {
            if (target != null) target.setFocus(true);
            return;
        }
        if (focus != null) focus.setFocus(false);
        focus = target;
        if (focus != null) focus.setFocus(true);
    }

    private void clearWidgetFocus() {
        if (focus != null) focus.setFocus(false);
        focus = null;
    }

    // ==================== 底栏 + 标签条 ====================

    private void buildChrome() {
        chrome.clear();

        int tabW = Theme.cyber() || Theme.hologram() ? 98 : 84, tabH = 20, gap = 4;
        int total = TABS.length * tabW + (TABS.length - 1) * gap;
        int tx = (VW - total) / 2;
        for (int i = 0; i < TABS.length; i++) {
            final Tab t = TABS[i];
            chrome.add(new TabButton(tx + i * (tabW + gap), 40, tabW, tabH, TAB_LABEL[i], t, () -> switchTab(t)));
        }

        scaleInfoLb = null;
        playPauseBtn = null;
        playPauseHint = null;
        if (Theme.hologram() && tab == Tab.TASK) return;
        int by = VH - 30;
        chrome.add(new Widget.Label(20, by + 4, "界面大小", false));

        // 滑条右边的数字输入框已按要求删除，比例直接显示在右侧信息文字里
        scaleSlider = new Widget.Slider(62, by, 132, 16, 50, 200, pendingPercent, 5);
        scaleSlider.onChange = v -> pendingPercent = v;
        chrome.add(scaleSlider);

        Widget.Button apply = new Widget.Button(200, by, 76, 16, "确认调整");
        apply.onPress = () -> {
            Settings.uiScalePercent = pendingPercent;
            Settings.save();
            toast("界面大小已保存：" + pendingPercent + "%");
        };
        chrome.add(apply);

        scaleInfoLb = new Widget.Label(282, by + 4, "", false);
        chrome.add(scaleInfoLb);

        // 右下角四个方形图标键：上一页 / 开始暂停 / 刷新 / 下一页
        int bx = 528;
        Widget.Button prev = new Widget.Button(bx, by, 24, 16, "");
        prev.iconPath = Icons.PREV;
        prev.onPress = () -> cycleTab(-1);
        chrome.add(prev);
        chrome.add(iconHint(bx, "上一页"));

        playPauseBtn = new Widget.Button(bx + 28, by, 24, 16, "");
        playPauseBtn.iconPath = PanelState.task == PanelState.Task.RUNNING ? Icons.PAUSE : Icons.PLAY;
        playPauseBtn.onPress = () -> {
            boolean running = PanelState.task == PanelState.Task.RUNNING;
            sendTaskAction(running ? "pause" : "continue", running ? "已发送暂停" : "已发送继续");
        };
        chrome.add(playPauseBtn);
        playPauseHint = iconHint(bx + 28, "暂停");
        chrome.add(playPauseHint);

        Widget.Button refresh = new Widget.Button(bx + 56, by, 24, 16, "");
        refresh.iconPath = Icons.REFRESH;
        refresh.onPress = () -> { PrereqStatus.refreshTree(); toast("状态已刷新"); };
        chrome.add(refresh);
        chrome.add(iconHint(bx + 56, "刷新"));

        Widget.Button next = new Widget.Button(bx + 84, by, 24, 16, "");
        next.iconPath = Icons.NEXT;
        next.onPress = () -> cycleTab(1);
        chrome.add(next);
        chrome.add(iconHint(bx + 84, "下一页"));
    }

    /** 图标键下方的一行说明（居中，画在底部木框上）。宽度按翻译后的字算，切语言也不会偏。 */
    private Widget.Label iconHint(int btnX, String text) {
        Font f = Minecraft.getInstance().font;
        Widget.Label lb = new Widget.Label(btnX + (24 - f.width(Lang.t(text))) / 2, VH - 12, text, false);
        lb.colorOverride = Theme.hologram() ? HologramTheme.SOFT : Theme.cyber() ? CyberTheme.SOFT
                : Theme.atlas() ? AtlasTheme.SOFT : 0xFFF0D9AE;
        return lb;
    }

    private void switchTab(Tab t) {
        if (tab == t) return;
        tab = t;
        hologramDrawer = false;
        if (Theme.hologram()) buildChrome();
        buildTab();
        if (t == Tab.TASK && PanelState.task != PanelState.Task.RUNNING) {
            // 用户主动来看任务页，立刻核一次服务端状态
            probeBudget = Math.max(probeBudget, 2);
            nextProbeMs = 0;
        }
    }

    private void cycleTab(int dir) {
        int i = (tab.ordinal() + dir + TABS.length) % TABS.length;
        switchTab(TABS[i]);
    }

    /** 标签键：选中的那条画成按下态并带金色下划线。 */
    private final class TabButton extends Widget {
        private final String text;
        private final Tab target;
        private final Runnable onPress;

        TabButton(int x, int y, int w, int h, String text, Tab target, Runnable onPress) {
            super(x, y, w, h);
            this.text = text;
            this.target = target;
            this.onPress = onPress;
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float dt) {
            boolean sel = PanelScreen.this.tab == target;
            Theme.tabFace(g, x, y, w, h, contains(mx, my), sel);
            Font f = Minecraft.getInstance().font;
            String label = Lang.t(text);
            g.drawString(f, label, x + (w - f.width(label)) / 2, y + (h - 8) / 2,
                    sel ? Theme.paperInk() : Theme.paperLabel(), false);
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            if (button == 0 && contains(mx, my)) {
                Widget.Button.playClick();
                onPress.run();
                return true;
            }
            return false;
        }
    }

    // ==================== 各标签页内容 ====================

    private void buildTab() {
        closeAtlasMap();
        hologramQuickAction = null;
        widgets.clear();
        focus = null;
        // 控件是新建的，强制 updateDynamic 重新灌入行列表
        shownLogVersion = -1;
        shownSetsVersion = -1;
        shownTaskSig = Long.MIN_VALUE;
        previewTa = null;
        previewLb = null;
        restoreBtn = null;
        startButton = null;
        savedTaskHint = null;
        resumeSavedBtn = replaceSavedBtn = null;
        taskButtons.clear();
        taskStatus = null;
        trimTa = null;
        trimConfirmToggle = null;
        trimRunBtn = null;
        canvas = null;
        heatPullBtn = null;
        heatHalfLb = null;
        logTa = null;
        setsTa = null;
        refreshLb = null;
        heatRadiusLb = null;
        switch (tab) {
            case GENERATE -> buildGenerate();
            case TASK -> buildTask();
            case TRIM -> buildTrim();
            case HEAT -> buildHeat();
            case LOG -> buildLog();
            case CONFIG -> buildConfig();
        }
    }

    // ---- 生成页 ----
    private void buildGenerate() {
        int xL = 28, wL = 300;
        int y = 76;

        widgets.add(new Widget.Label(xL, y, "维度", false));
        addDimensionPicker(xL, y + 11, wL, this::onGenParamChange);

        y += 34;
        widgets.add(new Widget.Label(xL, y, "形状", false));
        Widget.Cycle shape = new Widget.Cycle(xL, y + 11, wL, 16, "",
                SHAPES, SHAPE_NAMES, Math.max(0, SHAPES.indexOf(PanelState.shape)));
        shape.onChange = i -> { PanelState.shape = shape.value(); onGenParamChange(); };
        widgets.add(shape);

        y += 34;
        widgets.add(new Widget.Label(xL, y, "中心模式", false));
        Widget.Cycle center = new Widget.Cycle(xL, y + 11, wL, 16, "",
                CENTERS, CENTER_NAMES, Math.max(0, CENTERS.indexOf(PanelState.centerMode)));
        center.onChange = i -> { PanelState.centerMode = center.value(); onGenParamChange(); };
        widgets.add(center);

        y += 34;
        widgets.add(new Widget.Label(xL, y, "中心坐标 X / Z（指定坐标时生效）", false));
        // （报告 P1-9）输入非法时把状态写成越界哨兵而不是保留旧值：
        // 红框 + 校验拦截，不会出现"框里显示空、实际按 500 执行"的表里不一。
        Widget.Field xf = Widget.Field.num(xL, y + 11, 146, 16, PanelState.centerX, -30000000, 30000000);
        xf.onChanged = () -> { PanelState.centerX = xf.valid() ? (int) xf.longValue() : 30_000_001; onGenParamChange(); };
        widgets.add(xf);
        Widget.Field zf = Widget.Field.num(xL + 154, y + 11, 146, 16, PanelState.centerZ, -30000000, 30000000);
        zf.onChanged = () -> { PanelState.centerZ = zf.valid() ? (int) zf.longValue() : 30_000_001; onGenParamChange(); };
        widgets.add(zf);

        y += 34;
        widgets.add(new Widget.Label(xL, y, "主半径 / 第二半径（矩形与椭圆，单位方块）", false));
        Widget.Field rf = Widget.Field.num(xL, y + 11, 146, 16, PanelState.radius, 1, 1000000);
        rf.onChanged = () -> { PanelState.radius = rf.valid() ? (int) rf.longValue() : 0; onGenParamChange(); };
        widgets.add(rf);
        Widget.Field r2 = Widget.Field.num(xL + 154, y + 11, 146, 16, PanelState.radius2, 0, 1000000);
        r2.onChanged = () -> { PanelState.radius2 = r2.valid() ? (int) r2.longValue() : -1; onGenParamChange(); };
        widgets.add(r2);

        y += 34;
        Widget.Toggle particles = new Widget.Toggle(xL, y, 102, 16, "运行粒子", Settings.particles);
        particles.onChange = b -> { Settings.particles = b; Settings.save(); };
        widgets.add(particles);

        int xR = 344, wR = VW - 28 - xR;
        previewLb = new Widget.Label(xR, 76, previewCaption(), false);
        widgets.add(previewLb);
        previewTa = new Widget.TextArea(xR, 88, wR, 190);
        previewTa.onEdited = ls -> {
            manualPreviewLines = new ArrayList<>(ls);
            if (previewLb != null) previewLb.text = previewCaption();
            if (restoreBtn != null) restoreBtn.active = true;
            CommandRunner.cancelStartPending("生成参数已改动，重新点“开始生成”");
        };
        // 恢复跟随表单时同步一次当前内容
        if (manualPreviewLines != null) previewTa.setLines(manualPreviewLines);
        else refreshPreview();
        widgets.add(previewTa);

        Widget.Button start = new Widget.Button(xR, 286, wR, 22, "开始生成");
        start.iconPath = Icons.PLAY;
        start.onPress = this::doStart;
        widgets.add(start);
        startButton = start;

        int third = (wR - 12) / 3;
        Widget.Button copy = new Widget.Button(xR, 314, third, 18, "复制命令");
        copy.iconPath = Icons.COPY;
        copy.onPress = () -> {
            CommandRunner.copy(String.join("\n", effectivePreviewLines()));
            toast("命令已复制到剪贴板");
        };
        widgets.add(copy);
        Widget.Button reset = new Widget.Button(xR + third + 6, 314, third, 18, "重置表单");
        reset.stone = true;
        reset.onPress = () -> {
            PanelState.world = PrereqStatus.currentDimension();
            DimensionTasks.select(PanelState.world);
            PanelState.shape = "square";
            PanelState.centerMode = "here";
            PanelState.centerX = 0;
            PanelState.centerZ = 0;
            PanelState.radius = 500;
            PanelState.radius2 = 0;
            manualPreviewLines = null;
            onGenParamChange();
            buildTab();
            toast("表单已重置为默认值");
        };
        widgets.add(reset);
        restoreBtn = new Widget.Button(xR + 2 * (third + 6), 314, third, 18, "恢复自动预览");
        restoreBtn.stone = true;
        restoreBtn.active = manualPreviewLines != null;
        restoreBtn.onPress = () -> {
            CommandRunner.cancelStartPending("生成参数已改动，重新点“开始生成”");
            manualPreviewLines = null;
            refreshPreview();
            if (previewLb != null) previewLb.text = previewCaption();
            restoreBtn.active = false;
            toast("预览已恢复为跟随表单");
        };
        widgets.add(restoreBtn);

        savedTaskHint = new Widget.Label(xL, 276, "有未完成的旧任务，重开不会沿用旧进度。", false);
        savedTaskHint.visible = false;
        widgets.add(savedTaskHint);
        resumeSavedBtn = new Widget.Button(xL, 290, 145, 22, "继续旧任务");
        resumeSavedBtn.onPress = this::resumeSavedTask;
        resumeSavedBtn.visible = false;
        widgets.add(resumeSavedBtn);
        replaceSavedBtn = new Widget.Button(xL + 154, 290, 146, 22, "按新范围重开");
        replaceSavedBtn.textColor = Theme.DANGER;
        replaceSavedBtn.onPress = () -> doStart(true);
        replaceSavedBtn.visible = false;
        widgets.add(replaceSavedBtn);
    }

    private void addDimensionPicker(int x, int y, int w, Runnable onChange) {
        addDimensionPicker(x, y, w, 16, false, onChange);
    }

    private void addDimensionPicker(int x, int y, int w, int h, boolean compact, Runnable onChange) {
        var dimensions = PrereqStatus.dimensions();
        if (!dimensions.contains(PanelState.world)) {
            PanelState.world = PrereqStatus.currentDimension();
            DimensionTasks.select(PanelState.world);
        }
        var labels = compact ? dimensions.stream().map(PanelScreen::dimensionName).toList() : dimensions;
        var picker = new Widget.Cycle(x, y, w, h, "", dimensions, labels, Math.max(0, dimensions.indexOf(PanelState.world)));
        picker.cyberLeading = compact;
        picker.onChange = i -> {
            PanelState.world = picker.value();
            DimensionTasks.select(PanelState.world);
            PanelState.trimConfirmed = false;
            CommandRunner.clearCancelRequest();
            CommandRunner.cancelStartPending("所选维度已变更");
            if (tab == Tab.TASK) manualPreviewLines = null;
            onChange.run();
        };
        widgets.add(picker);
    }

    private static String dimensionName(String dim) {
        return switch (dim) {
            case "minecraft:overworld" -> Lang.english() ? "Overworld" : "主世界";
            case "minecraft:the_nether" -> Lang.english() ? "Nether" : "下界";
            case "minecraft:the_end" -> Lang.english() ? "The End" : "末地";
            default -> dim;
        };
    }

    private String previewCaption() {
        return manualPreviewLines == null
                ? "命令预览（点某行可改，执行的就是它）"
                : "命令预览（已手动编辑，执行的就是它）";
    }

    /**
     * 预览是自动跟随表单的；用户手动改过就不覆盖。
     * 手动内容存在 {@link #manualPreviewLines}，不随标签页销毁。
     */
    private void refreshPreview() {
        if (manualPreviewLines != null) return;
        if (previewTa == null) return;
        previewTa.setLines(Arrays.asList(CommandBuilder.buildPreview().split("\n")));
    }

    /** 改动共用的范围参数时，刷新预览并中止还在等待回包的操作。 */
    private void onGenParamChange() {
        PanelState.trimConfirmed = false;
        refreshPreview();
        if (CommandRunner.isStartPending()) {
            CommandRunner.cancelStartPending("生成参数已改动，重新点“开始生成”");
            toast("参数改过了，这次启动已取消，请重新点“开始生成”");
        }
    }

    /** 当前要执行的命令行：手动编辑过的预览优先，否则用表单生成的。 */
    private List<String> effectivePreviewLines() {
        if (manualPreviewLines != null) return CommandBuilder.parsePreviewLines(String.join("\n", manualPreviewLines));
        return CommandBuilder.buildSequence();
    }

    private void resumeSavedTask() {
        var notice = CommandRunner.startNotice();
        if (notice == null || notice.result() != CommandRunner.StartResult.SAVED_TASK) return;
        String world = notice.world();
        if (!CommandRunner.send(CommandBuilder.taskCommand("continue", world))) {
            toast("当前无法发送此指令");
            return;
        }
        PanelState.world = world;
        DimensionTasks.select(world);
        switchTab(Tab.TASK);
        toast("已发送继续");
    }

    private void doStart() { doStart(false); }

    private void doStart(boolean replaceSaved) {
        PrereqStatus.refreshTree();
        if (CommandRunner.isStartPending()) {
            toast("上一条两阶段指令还在等服务端确认，稍等一下再点");
            return;
        }
        if (manualPreviewLines == null) {
            // 跟随表单：校验表单本身（报告 P1-8：手动预览模式不再拿无关表单字段卡人）
            List<String> problems = CommandBuilder.validate();
            if (!problems.isEmpty()) {
                toast("参数有误：" + problems.get(0));
                PanelState.log(PanelState.Level.WARN, "表单校验未通过：" + String.join("；", problems));
                return;
            }
        }
        if (!PrereqStatus.supports("start")) {
            toast("当前连接不能执行预生成指令");
            return;
        }
        List<String> lines = effectivePreviewLines();
        String bad = CommandBuilder.previewSanityCheck(lines);
        if (bad != null) {
            toast(bad);
            PanelState.log(PanelState.Level.WARN, bad);
            return;
        }
        // 手动预览保留编辑后的次序，范围设置仍须逐条收到成功回复。
        long now = System.currentTimeMillis();
        if (manualPreviewLines != null && now - lastManualSendMs < 1200) {
            toast("刚发过一遍，稍等一下再点（避免连点重复发送）");
            return;
        }
        if (!CommandRunner.beginStartSequence(lines, replaceSaved)) {
            toast("无法发送指令，请检查连接");
            return;
        }
        if (manualPreviewLines != null) lastManualSendMs = now;
        toast("正在执行命令，范围设置成功后才会继续");
    }

    // ---- 任务页 ----
    private void buildTask() {
        if (Theme.hologram()) {
            buildHologramTask();
            return;
        }
        if (Theme.cyber()) {
            addTaskStatus(36, 322, 399, 33, false);
            buildTaskControls(469, 102, 156, 18, 23, 267, true);
            return;
        }
        int x0 = 28, cw = 372;
        int y = 76;
        // 总进度：没有任务时画成空条（不跑流水灯），只有任务在跑但数字还没来时才是“未知”
        widgets.add(new Widget.RowCard(x0, y, cw, 46, "总进度", Icons.GRID,
                () -> PanelState.percent < 0
                        ? (PanelState.task == PanelState.Task.RUNNING ? -1 : 0)
                        : PanelState.percent / 100.0,
                () -> PanelState.percent < 0 ? "--" : String.format("%.0f%%", PanelState.percent)));
        y += 54;
        widgets.add(new Widget.RowCard(x0, y, cw, 46, "已生成区块", Icons.CHART,
                () -> (PanelState.processed >= 0 && PanelState.total > 0)
                        ? PanelState.processed / (double) PanelState.total
                        : (PanelState.task == PanelState.Task.RUNNING ? -1 : 0),
                () -> Theme.fmtCount(PanelState.processed) + " / " + Theme.fmtCount(PanelState.total)));
        y += 54;
        widgets.add(new Widget.RowCard(x0, y, cw, 46, "生成速度", Icons.PLAY,
                () -> PanelState.rate < 0 ? 0 : Math.min(1.0, PanelState.rate / 50.0),
                () -> PanelState.rate < 0 ? "--" : String.format("%.1f 区块/秒", PanelState.rate)));

        widgets.add(new Widget.Label(x0, 240, "最近状态与异常", false));
        boolean atlas = Theme.atlas();
        addTaskStatus(x0, 252, atlas ? cw - 134 : cw, 110, atlas);
        if (atlas) {
            atlasMap = new AtlasMap(x0 + cw - 122, 252);
            widgets.add(atlasMap);
        }
        buildTaskControls(416, 76, 216, 22, 27, 267, false);
    }

    private void addTaskStatus(int x, int y, int w, int h, boolean paper) {
        taskStatus = new Widget.ScrollText(x, y, w, h);
        taskStatus.paper = paper;
        taskStatus.translate = true;
        widgets.add(taskStatus);
    }

    private void buildHologramTask() {
        int y = 370;
        Font font = Minecraft.getInstance().font;
        widgets.add(new Widget.Label(24, y + 5, "任务维度", false));
        int dimX = 24 + font.width(Lang.t("任务维度")) + 9;
        addDimensionPicker(dimX, y, 278 - dimX, 19, true, this::probeTaskDimension);

        if (hologramDrawer) {
            addTaskStatus(43, 110, 365, 220, false);
            buildTaskControls(430, 110, 186, 20, 25, 0, false);
            startButton.hologramPrimary = true;
        } else {
            hologramQuickAction = new Widget.Button(288, y, 119, 19, "开始生成");
            hologramQuickAction.hologramPrimary = true;
            hologramQuickAction.onPress = () -> {
                switch (PanelState.task) {
                    case RUNNING -> sendTaskAction("pause", "已发送暂停");
                    case PAUSED -> sendTaskAction("continue", "已发送继续");
                    default -> doStart();
                }
            };
            widgets.add(hologramQuickAction);
        }
        Widget.Button more = new Widget.Button(414, y, 112, 19, hologramDrawer ? "返回投影" : "更多操作");
        more.onPress = () -> {
            hologramDrawer = !hologramDrawer;
            buildTab();
        };
        widgets.add(more);
        Widget.Button close = new Widget.Button(533, y, 103, 19, "关闭投影");
        close.onPress = this::onClose;
        widgets.add(close);
    }

    private void probeTaskDimension() {
        probeBudget = Math.max(probeBudget, 2);
        nextProbeMs = 0;
    }

    private void buildTaskControls(int bx, int by, int bw, int h, int pitch, int dimY, boolean cyber) {
        Widget.Button forceStart = new Widget.Button(bx, by, bw, h, "开始生成");
        forceStart.iconPath = Icons.PLAY;
        forceStart.onPress = this::doStart;
        widgets.add(forceStart);
        startButton = forceStart;
        forceStart.cyberLeading = true;
        Widget.Button pause = new Widget.Button(bx, by += pitch, bw, h, "暂停生成");
        pause.iconPath = Icons.PAUSE;
        pause.onPress = () -> sendTaskAction("pause", "已发送暂停");
        taskButtons.put("pause", pause);
        widgets.add(pause);
        Widget.Button resume = new Widget.Button(bx, by += pitch, bw, h, "继续生成");
        resume.iconPath = Icons.PLAY;
        resume.onPress = () -> sendTaskAction("continue", "已发送继续");
        taskButtons.put("continue", resume);
        widgets.add(resume);
        Widget.Button cancel = new Widget.Button(bx, by += pitch, bw, h, "取消生成");
        cancel.iconPath = Icons.STOP;
        cancel.textColor = Theme.DANGER;
        cancel.onPress = () -> sendTaskAction("cancel", "已请求取消，等待服务器提示");
        taskButtons.put("cancel", cancel);
        widgets.add(cancel);
        Widget.Button confirm = new Widget.Button(bx, by += pitch, bw, h, "确认取消");
        confirm.iconPath = Icons.STOP;
        confirm.textColor = Theme.DANGER;
        confirm.active = CommandRunner.canConfirmCancel();
        confirm.onPress = () -> toast(CommandRunner.confirmCancel()
                ? "已发送取消确认，等待服务器处理" : "请先点取消生成，并等待服务器提示");
        taskButtons.put("confirm", confirm);
        widgets.add(confirm);
        Widget.Button prog = new Widget.Button(bx, by += pitch, bw, h, "刷新进度");
        prog.iconPath = Icons.REFRESH;
        prog.onPress = () -> sendTaskAction("progress", "已请求最新进度");
        taskButtons.put("progress", prog);
        widgets.add(prog);
        Widget.Button clear = new Widget.Button(bx, by + pitch, bw, h, "清除本地状态");
        clear.stone = true;
        clear.onPress = () -> {
            DimensionTasks.clearSelected();
            toast("本地状态已清零（不影响服务端任务）");
        };
        widgets.add(clear);

        if (cyber) for (Widget.Button b : List.of(pause, resume, cancel, confirm, prog, clear)) b.cyberLeading = true;
        if (dimY > 0) {
            widgets.add(new Widget.Label(bx, dimY, "任务维度", false));
            addDimensionPicker(bx, dimY + 13, bw, 16, cyber, this::probeTaskDimension);
        }
        int hintY = dimY > 0 ? 314 : 294;
        Font font = Minecraft.getInstance().font;
        for (String hint : List.of("收到取消提示后可确认。", "没有运行任务不代表已完成。")) {
            for (String line : Widget.wrap(font, Lang.t(hint), bw)) {
                widgets.add(new Widget.Label(bx, hintY, line, false));
                hintY += 12;
            }
            hintY += 2;
        }
    }

    private void sendTaskAction(String sub, String success) {
        String command = sub.equals("progress") ? CommandBuilder.command(sub) : CommandBuilder.taskCommand(sub, PanelState.world);
        toast(CommandRunner.send(command) ? success : "当前无法发送此指令");
    }

    // ---- 清理页 ----
    private void buildTrim() {
        int x0 = 28, w0 = 300;
        Widget.Label warn = new Widget.Label(x0, 76, "清理（trim）会删除所选范围外的区块，不能撤销。", false);
        warn.colorOverride = Theme.DANGER;
        widgets.add(warn);
        widgets.add(new Widget.Label(x0, 90, "请先备份存档，清理完后完全重启游戏或服务器。", false));
        PanelState.trimConfirmed = false;

        int y = 108;
        widgets.add(new Widget.Label(x0, y, "维度", false));
        addDimensionPicker(x0, y + 11, w0, this::onTrimParamChange);

        y += 30;
        widgets.add(new Widget.Label(x0, y, "按什么形状清理", false));
        Widget.Cycle shape = new Widget.Cycle(x0, y + 11, w0, 16, "",
                SHAPES, SHAPE_NAMES, Math.max(0, SHAPES.indexOf(PanelState.shape)));
        shape.onChange = i -> { PanelState.shape = shape.value(); onTrimParamChange(); };
        widgets.add(shape);

        y += 30;
        widgets.add(new Widget.Label(x0, y, "保留范围的中心坐标 X / Z", false));
        Widget.Field xf = Widget.Field.num(x0, y + 11, 146, 16, PanelState.centerX, -30000000, 30000000);
        xf.onChanged = () -> { PanelState.centerX = xf.valid() ? (int) xf.longValue() : 30_000_001; onTrimParamChange(); };
        widgets.add(xf);
        Widget.Field zf = Widget.Field.num(x0 + 154, y + 11, 146, 16, PanelState.centerZ, -30000000, 30000000);
        zf.onChanged = () -> { PanelState.centerZ = zf.valid() ? (int) zf.longValue() : 30_000_001; onTrimParamChange(); };
        widgets.add(zf);

        y += 30;
        // 清理和生成用同一套规则，椭圆可以单独设置第二半径。
        widgets.add(new Widget.Label(x0, y, "保留半径 / 第二半径（矩形与椭圆，单位方块）", false));
        Widget.Field rf = Widget.Field.num(x0, y + 11, 146, 16, PanelState.radius, 1, 1000000);
        rf.onChanged = () -> { PanelState.radius = rf.valid() ? (int) rf.longValue() : 0; onTrimParamChange(); };
        widgets.add(rf);
        Widget.Field r2 = Widget.Field.num(x0 + 154, y + 11, 146, 16, PanelState.radius2, 0, 1000000);
        r2.onChanged = () -> { PanelState.radius2 = r2.valid() ? (int) r2.longValue() : -1; onTrimParamChange(); };
        widgets.add(r2);

        y += 32;
        Widget.Toggle confirm = new Widget.Toggle(x0, y, 300, 16, "我确认要清理", PanelState.trimConfirmed);
        widgets.add(confirm);
        trimConfirmToggle = confirm;

        y += 24;
        Widget.Button run = new Widget.Button(x0, y, 300, 22, "执行清理");
        run.iconPath = Icons.TRIM;
        run.textColor = Theme.DANGER;
        run.active = false;
        confirm.onChange = b -> PanelState.trimConfirmed = b;
        run.onPress = this::doTrim;
        widgets.add(run);
        trimRunBtn = run;

        int xR = 344, wR = VW - 28 - xR;
        widgets.add(new Widget.Label(xR, 76, "将要执行的指令", false));
        Widget.Label seqNote = new Widget.Label(xR, 90, "只提交清理请求，不会自动确认", false);
        seqNote.colorOverride = Theme.INK_SOFT;
        widgets.add(seqNote);
        trimTa = new Widget.ScrollText(xR, 104, wR, 148);
        widgets.add(trimTa);
        Widget.Button copy = new Widget.Button(xR, 258, wR, 18, "复制清理指令");
        copy.iconPath = Icons.COPY;
        copy.onPress = () -> {
            String request = CommandBuilder.buildTrimRequest();
            if (request == null) { toast("当前无法提交清理请求"); return; }
            CommandRunner.copy("/" + request);
            toast("已复制");
        };
        widgets.add(copy);
        widgets.add(new Widget.Label(xR, 287, "先核对服务端提示里的清理范围", false));
        widgets.add(new Widget.Label(xR, 300, "只按聊天栏的最新提示手动确认", false));
        rebuildTrimPreview();
    }

    /** 改了任何一个清理参数，旧的“我确认要清理”立即作废（防止带着旧勾选误删）。 */
    private void onTrimParamChange() {
        PanelState.trimConfirmed = false;
        if (trimConfirmToggle != null && trimConfirmToggle.on) {
            trimConfirmToggle.on = false;
            trimConfirmToggle.syncLabel();
        }
        if (trimRunBtn != null) trimRunBtn.active = false;
        CommandRunner.cancelStartPending("生成参数已改动，重新点“开始生成”");
        manualPreviewLines = null;
        rebuildTrimPreview();
    }

    private void doTrim() {
        if (!PanelState.trimConfirmed) { toast("请先勾选确认"); return; }
        List<String> problems = CommandBuilder.validateTrim();
        if (!problems.isEmpty()) {
            toast("参数有误：" + problems.get(0));
            return;
        }
        if (!CommandRunner.requestTrim()) {
            toast("当前无法提交清理请求");
            return;
        }
        toast("已提交清理请求，请核对聊天栏提示。");
        trimConfirmToggle.on = false;
        trimConfirmToggle.syncLabel();
        trimRunBtn.active = false;
    }

    private void rebuildTrimPreview() {
        if (trimTa == null) return;
        List<Widget.Line> out = new ArrayList<>();
        String request = CommandBuilder.buildTrimRequest();
        if (request == null) {
            out.add(new Widget.Line(Lang.t("当前无法提交清理请求"), Theme.BTN_TEXT_OFF));
        } else {
            out.add(new Widget.Line("/" + request, Theme.DANGER));
            out.add(new Widget.Line(Lang.t("维度") + ": " + PanelState.world, Theme.TEXT_LIGHT));
            out.add(new Widget.Line(Lang.t("中心坐标 X / Z") + ": " + PanelState.centerX + " / " + PanelState.centerZ, Theme.TEXT_LIGHT));
            out.add(new Widget.Line(Lang.t("保留半径") + ": " + PanelState.radius +
                    (CommandBuilder.shapeHasRadius2(PanelState.shape) && PanelState.radius2 > 0 ? " / " + PanelState.radius2 : ""), Theme.TEXT_LIGHT));
        }
        trimTa.setLines(out);
    }

    // ---- 热力图页 ----
    private void buildHeat() {
        heatHalf = Settings.heatmapRadius;
        canvas = new Widget.HeatCanvas(28, 76, 400, 286);
        canvas.half = heatHalf;
        widgets.add(canvas);

        rebuildDims();

        int xR = 444, wR = 188;
        widgets.add(new Widget.Label(xR, 76, "维度", false));
        Widget.Cycle dim = new Widget.Cycle(xR, 87, wR, 16, "",
                new ArrayList<>(dims), new ArrayList<>(dimNames), Math.max(0, dims.indexOf(heatDim)));
        canvas.dimension = heatDim;
        dim.onChange = i -> { heatDim = canvas.dimension = dim.value(); };
        widgets.add(dim);

        widgets.add(new Widget.Label(xR, 116, "窗口半径（区块，最大 256）", false));
        Widget.Slider half = new Widget.Slider(xR, 127, wR, 16, 16, 256, heatHalf, 16);
        half.onChange = v -> {
            heatHalf = v;
            // 滑完即写入设置：之前只改内存值，重开面板就回到默认（报告 P1-30）
            Settings.heatmapRadius = v;
            Settings.save();
            if (canvas != null) canvas.half = v;
        };
        widgets.add(half);
        heatHalfLb = new Widget.Label(xR, 148, "", false);
        widgets.add(heatHalfLb);

        Widget.Button pull = new Widget.Button(xR, 172, wR, 22, "拉取热力图");
        pull.iconPath = Icons.GRID;
        pull.onPress = this::pullHeatmap;
        widgets.add(pull);
        heatPullBtn = pull;

        Widget.Button clear = new Widget.Button(xR, 200, wR, 18, "清空显示");
        clear.stone = true;
        // （报告 P2-6）清空同时作废"请求中"状态，否则按钮最长 12 秒卡在"扫描中…"
        clear.onPress = () -> {
            PanelState.heat = null;
            PanelState.heatRange = null;
            PanelState.heatRequestSentMs = 0;
            PanelState.heatNoServer = false;
            PanelState.nextHeatRequestId();   // 作废在途回包，清空后旧扫描结果不再回灌
            if (heatPullBtn != null) { heatPullBtn.active = true; heatPullBtn.label = "拉取热力图"; }
            toast("已清空热力图");
        };
        widgets.add(clear);

        widgets.add(new Widget.Label(xR, 230, "金线 = 生成表单范围", false));
        widgets.add(new Widget.Label(xR, 244, "金色 = 范围内尚未存档", false));
        widgets.add(new Widget.Label(xR, 258, "绿色 = 范围内已存档", false));
        widgets.add(new Widget.Label(xR, 272, "灰色 = 其他已存档区块", false));
        widgets.add(new Widget.Label(xR, 294, "只读取存档，不加载区块。", false));
        widgets.add(new Widget.Label(xR, 308, "改完范围后请重新拉取。", false));
    }

    private void rebuildDims() {
        dims.clear();
        dimNames.clear();
        if (NetClient.serverWorlds != null && !NetClient.serverWorlds.isEmpty()) {
            dims.addAll(NetClient.serverWorlds);
        } else {
            dims.add("minecraft:overworld");
            dims.add("minecraft:the_nether");
            dims.add("minecraft:the_end");
        }
        for (String d : dims) dimNames.add(d.replace("minecraft:", ""));
        if (!dims.contains(heatDim)) heatDim = dims.get(0);
    }

    private void pullHeatmap() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        boolean sameWorld = heatDim.equals(PanelState.world);
        boolean sameAsPlayer = heatDim.equals(mc.level.dimension().location().toString());
        int cx = sameAsPlayer ? mc.player.blockPosition().getX() >> 4 : 0;
        int cz = sameAsPlayer ? mc.player.blockPosition().getZ() >> 4 : 0;
        if (sameWorld) {
            switch (PanelState.centerMode) {
                case "coords" -> {
                    if (Math.abs((long) PanelState.centerX) > 30_000_000 || Math.abs((long) PanelState.centerZ) > 30_000_000) {
                        toast("生成表单的中心坐标无效");
                        return;
                    }
                    cx = PanelState.centerX >> 4;
                    cz = PanelState.centerZ >> 4;
                }
                case "spawn" -> {
                    var spawn = NetClient.heatSpawn(heatDim);
                    if (spawn == null) {
                        toast("无法读取所选维度的出生点，请改用指定坐标");
                        return;
                    }
                    cx = spawn.getX() >> 4;
                    cz = spawn.getZ() >> 4;
                }
                default -> {
                    if (!sameAsPlayer) {
                        toast("当前位置只能用于玩家所在维度");
                        return;
                    }
                    // Chunky 先将玩家的实际坐标截断为整数，再换算成区块。
                    if (PrereqStatus.isChunky()) {
                        cx = (int) mc.player.getX() >> 4;
                        cz = (int) mc.player.getZ() >> 4;
                    }
                }
            }
        }
        var range = sameWorld ? new PanelState.HeatRange(PanelState.shape, PanelState.radius,
                CommandBuilder.shapeHasRadius2(PanelState.shape) ? PanelState.radius2 : 0) : null;
        NetClient.requestHeatmap(heatDim, cx, cz, heatHalf, range);
        toast("正在扫描 " + heatDim + "（±" + heatHalf + " 区块）");
    }

    // ---- 日志页 ----
    private void buildLog() {
        widgets.add(new Widget.Label(28, 78, "过滤", false));
        Widget.Cycle filter = new Widget.Cycle(64, 74, 150, 18, "",
                Arrays.asList(LOG_FILTER_NAMES), logFilter);
        filter.onChange = i -> { logFilter = i; shownLogVersion = -1; };   // 换过滤条件立刻重建列表
        widgets.add(filter);

        Widget.Button copyAll = new Widget.Button(300, 74, 78, 18, "复制全部");
        copyAll.onPress = () -> {
            CommandRunner.copy(PanelState.logDump());
            toast("日志已复制");
        };
        widgets.add(copyAll);
        Widget.Button copyErr = new Widget.Button(384, 74, 78, 18, "复制异常");
        copyErr.onPress = () -> {
            String s = PanelState.logErrorDump();
            CommandRunner.copy(s.isBlank() ? "(没有警告或错误)" : s);
            toast("异常日志已复制");
        };
        widgets.add(copyErr);
        Widget.Button export = new Widget.Button(468, 74, 78, 18, "导出文件");
        export.onPress = () -> exportText("log-" + stamp() + ".txt", PanelState.logDump());
        widgets.add(export);
        Widget.Button clear = new Widget.Button(552, 74, 80, 18, "清空");
        clear.stone = true;
        clear.onPress = () -> { PanelState.clearLog(); toast("日志已清空"); };
        widgets.add(clear);

        logTa = new Widget.ScrollText(28, 100, 604, 262);
        widgets.add(logTa);
    }

    private List<Widget.Line> logLines() {
        List<Widget.Line> out = new ArrayList<>();
        for (PanelState.Entry e : PanelState.logSnapshot()) {
            if (logFilter == 1 && e.level != PanelState.Level.WARN && e.level != PanelState.Level.ERROR) continue;
            if (logFilter == 2 && e.level != PanelState.Level.CMD) continue;
            out.add(new Widget.Line(e.text, levelColor(e.level)));
        }
        if (out.isEmpty()) out.add(new Widget.Line("（暂无日志）", Theme.BTN_TEXT_OFF));
        return out;
    }

    private static int levelColor(PanelState.Level lv) {
        return switch (lv) {
            case CMD -> Theme.GOLD;
            case WARN -> Theme.WARN;
            case ERROR -> 0xFFFF7A66;
            case OK -> Theme.GREEN_HI;
            default -> Theme.TEXT_LIGHT;
        };
    }

    // ---- 配置页 ----
    private void buildConfig() {
        int x0 = 28, w0 = 280;
        widgets.add(new Widget.Label(x0, 76, "面板选项", true));

        // ---- 面板语言：中文 / English ----
        // 选项名故意不进翻译表，所以中文界面显示「中文」、英文界面也显示「中文」，
        // 是语言选择器该有的样子（自己翻自己就没法选了）。
        Widget.Cycle langCy = new Widget.Cycle(x0, 94, w0, 16, "面板语言  ",
                java.util.List.of(Lang.ZH, Lang.EN),
                java.util.List.of("中文", "English"),
                Lang.english() ? 1 : 0);
        langCy.onChange = i -> {
            Settings.language = i == 1 ? Lang.EN : Lang.ZH;
            Settings.languageChosen = true;
            Settings.save();
            Lang.invalidate();      // 缓存里全是旧语言的结果，必须清
            buildChrome();          // 底栏、标签条的文字也要跟着换
            buildTab();
            toast("面板语言已切换");
        };
        widgets.add(langCy);

        List<PanelStyle> styles = List.of(PanelStyle.values());
        Widget.Cycle theme = new Widget.Cycle(x0, 114, w0, 16, "面板主题  ",
                styles.stream().map(PanelStyle::id).toList(), styles.stream().map(PanelStyle::label).toList(),
                styles.indexOf(Settings.panelStyle));
        theme.onChange = i -> {
            Settings.panelStyle = styles.get(i);
            Settings.save();
            buildChrome();
            toast("面板主题已切换");
        };
        widgets.add(theme);

        Widget.Toggle particles = new Widget.Toggle(x0, 134, w0, 16, "运行粒子", Settings.particles);
        particles.onChange = b -> { Settings.particles = b; Settings.save(); };
        widgets.add(particles);
        Widget.Toggle sounds = new Widget.Toggle(x0, 154, w0, 16, "完成提示音", Settings.sounds);
        sounds.onChange = b -> { Settings.sounds = b; Settings.save(); };
        widgets.add(sounds);
        Widget.Toggle deco = new Widget.Toggle(x0, 174, w0, 16, "边角装饰", Settings.decorations);
        deco.onChange = b -> { Settings.decorations = b; Settings.save(); };
        widgets.add(deco);

        Widget.Toggle taskChat = new Widget.Toggle(x0, 194, w0, 16, "聊天栏任务播报", Settings.taskChat);
        taskChat.onChange = b -> { Settings.taskChat = b; Settings.save(); };
        widgets.add(taskChat);

        widgets.add(new Widget.Label(x0, 216, "进度自动刷新（秒，0 = 关）", false));
        Widget.Slider refresh = new Widget.Slider(x0, 228, 190, 16, 0, 60, Settings.progressRefreshSec, 1);
        refresh.onChange = v -> { Settings.progressRefreshSec = v; Settings.save(); };
        widgets.add(refresh);
        refreshLb = new Widget.Label(x0 + 198, 232, "", false);
        widgets.add(refreshLb);

        widgets.add(new Widget.Label(x0, 250, "热力图默认窗口（区块）", false));
        Widget.Slider heatR = new Widget.Slider(x0, 262, 190, 16, 16, 256, Settings.heatmapRadius, 16);
        heatR.onChange = v -> { Settings.heatmapRadius = v; Settings.save(); };
        widgets.add(heatR);
        heatRadiusLb = new Widget.Label(x0 + 198, 266, "", false);
        widgets.add(heatRadiusLb);

        Widget.Button save = new Widget.Button(x0, 284, 132, 20, "保存设置");
        save.onPress = () -> { Settings.save(); toast("设置已保存"); };
        widgets.add(save);
        Widget.Button def = new Widget.Button(x0 + 148, 284, 132, 20, "恢复默认");
        def.stone = true;
        def.onPress = () -> {
            Settings.particles = true;
            Settings.sounds = true;
            Settings.taskChat = true;
            Settings.decorations = true;
            Settings.panelStyle = PanelStyle.NATURAL;
            Settings.progressRefreshSec = 5;
            Settings.heatmapRadius = 128;
            // 界面大小也一并恢复（之前漏了这项，恢复默认后滑条还是老值）
            Settings.uiScalePercent = 100;
            pendingPercent = 100;
            Settings.save();
            buildChrome();
            buildTab();
            toast("已恢复默认设置");
        };
        widgets.add(def);

        Widget.Button open = new Widget.Button(x0, 312, 132, 20, "打开面板文件夹");
        open.iconPath = Icons.FOLDER;
        open.onPress = () -> {
            try {
                Path d = ChunkSmithGuiPaths.ensurePanelDir();
                Util.getPlatform().openFile(d.toFile());
            } catch (Throwable t) {
                toast("打不开文件夹：" + t.getMessage());
            }
        };
        widgets.add(open);

        // ---- 关于：作者与开源地址 ----
        widgets.add(new Widget.Label(x0, 343, "作者 BarryAlen777", false));
        Widget.Button repo = new Widget.Button(x0 + 148, 312, 132, 20, "打开开源项目");
        repo.stone = true;
        repo.onPress = () -> {
            try {
                Util.getPlatform().openUri("https://github.com/BarryAlen777/Chunky_modern_gui");
            } catch (Throwable t) {
                toast("打不开链接：" + t.getMessage());
            }
        };
        widgets.add(repo);

        int xR = 340, wR = VW - 28 - xR;
        if (PrereqStatus.isChunky()) {
            widgets.add(new Widget.Label(xR, 76, "Chunky 不提供面板的 set 备份功能。", true));
            return;
        }
        widgets.add(new Widget.Label(xR, 76, "/cs set 改动备份（可回滚）", true));
        setsTa = new Widget.ScrollText(xR, 94, wR, 176);
        widgets.add(setsTa);

        Widget.Button rollback = new Widget.Button(xR, 278, 138, 18, "回滚最近一次");
        rollback.iconPath = Icons.ROLLBACK;
        rollback.active = PrereqStatus.supports("set");
        rollback.onPress = () -> {
            // （报告 P2-3）先弹出记录、发送失败立刻原样放回去：
            // 之前发送失败记录就丢了，用户以为还能回滚实际备份没了。
            PanelState.SetRec rec = PanelState.popRollback();
            if (rec == null) { toast("没有可回滚的改动"); return; }
            String[] r = PanelState.rollbackTarget(rec);
            // 走回滚专用通道：服务端确认成功后不会再往历史里记一条（避免反复回滚来回记）
            if (!CommandRunner.sendRollbackSet(r[0], r[1], rec)) {
                PanelState.restoreRollback(rec);
                toast("回滚发送失败（不在世界里？），备份记录已放回");
                return;
            }
            toast("已发送回滚 " + r[0] + " = " + r[1] + "，等服务端确认");
        };
        widgets.add(rollback);
        Widget.Button export = new Widget.Button(xR + 146, 278, wR - 146, 18, "导出备份");
        export.onPress = () -> exportText("sets-" + stamp() + ".txt", PanelState.setsDump());
        widgets.add(export);
        Widget.Button clear = new Widget.Button(xR, 302, wR, 18, "清空备份记录");
        clear.stone = true;
        clear.onPress = () -> { PanelState.clearSets(); toast("备份记录已清空"); };
        widgets.add(clear);
    }

    // ==================== 动态内容刷新 ====================

    private void updateDynamic() {
        long now = System.currentTimeMillis();
        boolean starting = CommandRunner.isStartPending();
        var notice = CommandRunner.startNotice();
        if (notice != shownStartNotice) {
            shownStartNotice = notice;
            if (notice != null) {
                if (notice.result() == CommandRunner.StartResult.SAVED_TASK && tab == Tab.TASK) switchTab(Tab.GENERATE);
                toast(switch (notice.result()) {
                    case STARTED -> "生成任务已启动";
                    case SAVED_TASK -> "发现旧任务，请在生成页选择继续或重开";
                    case ALREADY_RUNNING -> "这个维度的任务已经在运行，请到任务页查看";
                    case DISK_WARNING -> "磁盘空间可能不足，请查看日志；未自动确认";
                    case RADIUS_LIMIT -> "半径超过服务器上限，请缩小后再试";
                    case FAILED -> "启动未确认，请查看日志";
                    case TIMEOUT -> "未收到启动结果，请查看任务页或日志";
                });
            }
        }
        boolean savedTask = notice != null && notice.result() == CommandRunner.StartResult.SAVED_TASK;
        if (savedTaskHint != null) {
            savedTaskHint.visible = resumeSavedBtn.visible = replaceSavedBtn.visible = savedTask;
            resumeSavedBtn.active = savedTask && !starting && PrereqStatus.supports("continue");
            replaceSavedBtn.active = savedTask && !starting && PrereqStatus.supports("confirm");
        }
        if (startButton != null) {
            startButton.active = PrereqStatus.supports("start") && !starting && !(tab == Tab.GENERATE && savedTask);
            startButton.label = starting ? "等待启动结果…" : "开始生成";
        }
        taskButtons.forEach((sub, button) -> button.active = switch (sub) {
            case "confirm" -> CommandRunner.canConfirmCancel();
            case "cancel" -> !starting && PrereqStatus.supports("cancel") && PrereqStatus.supports("confirm");
            case "progress" -> PrereqStatus.supports("progress");
            default -> !starting && PrereqStatus.supports(sub);
        });
        if (Theme.cyber() && tab == Tab.TASK) {
            var pause = taskButtons.get("pause");
            var resume = taskButtons.get("continue");
            if (pause != null) pause.cyberPrimary = PanelState.task == PanelState.Task.RUNNING;
            if (resume != null) resume.cyberPrimary = PanelState.task == PanelState.Task.PAUSED;
        }
        if (hologramQuickAction != null) {
            boolean running = PanelState.task == PanelState.Task.RUNNING;
            boolean paused = PanelState.task == PanelState.Task.PAUSED;
            hologramQuickAction.label = running ? "暂停生成" : paused ? "继续生成"
                    : starting ? "等待启动结果…" : "开始生成";
            hologramQuickAction.iconPath = running ? Icons.PAUSE : Icons.PLAY;
            hologramQuickAction.active = !starting && PrereqStatus.supports(running ? "pause" : paused ? "continue" : "start");
        }
        if (playPauseBtn != null) {
            boolean running = PanelState.task == PanelState.Task.RUNNING;
            playPauseBtn.active = !starting && PrereqStatus.supports(running ? "pause" : "continue");
            playPauseBtn.iconPath = running ? Icons.PAUSE : Icons.PLAY;
            if (playPauseHint != null) playPauseHint.text = running ? "暂停" : "继续";
        }
        // 任务转为“已完成”的那一帧：面板边缘来一次金色爆闪（粒子功能此前没接上，报告 P2-13）
        if (Settings.particles && !Theme.hologram() && lastTask != PanelState.Task.DONE && PanelState.task == PanelState.Task.DONE) {
            GuiParticles.burst(0, 0, VW, VH);
        }
        lastTask = PanelState.task;

        if (taskStatus != null) {
            // （报告 P2-11）任务状态行按内容签名重建：数字没变就不每帧 new 5 个 Line
            long sig = taskSignature();
            if (sig != shownTaskSig) {
                taskStatus.setLines(taskLines());
                shownTaskSig = sig;
            }
        }
        // 日志 / 备份列表按版本号重建：数据没变就不每帧 new 几百个 Line 对象（报告 P1-19）
        if (logTa != null && shownLogVersion != PanelState.logVersion) {
            logTa.setLines(logLines());
            shownLogVersion = PanelState.logVersion;
        }
        if (setsTa != null && shownSetsVersion != PanelState.setsVersion) {
            setsTa.setLines(setLines());
            shownSetsVersion = PanelState.setsVersion;
        }
        if (heatHalfLb != null) heatHalfLb.text = "当前 ±" + heatHalf + " 区块";
        if (refreshLb != null) refreshLb.text = Settings.progressRefreshSec + " 秒";
        if (heatRadiusLb != null) heatRadiusLb.text = Settings.heatmapRadius + " 区块";

        if (trimRunBtn != null) trimRunBtn.active = PanelState.trimConfirmed && !starting
                && PrereqStatus.supports("trim") && PrereqStatus.supports("confirm");

        // 握手晚于建页到达时，维度下拉跟着刷新（报告 P1-31）。只在内容真变了时重建一次。
        if (tab == Tab.HEAT && NetClient.serverWorlds != shownWorlds) {
            shownWorlds = NetClient.serverWorlds;
            rebuildDims();
            buildTab();
            return;
        }

        if (canvas != null) {
            // 请求进行中禁用“拉取热力图”，防止连点起多个并发扫描（报告 P1-32）
            if (heatPullBtn != null) {
                boolean pending = !PanelState.heatNoServer
                        && PanelState.heatRequestSentMs > 0
                        && now - PanelState.heatRequestSentMs < 12000
                        && (PanelState.heat == null || PanelState.heat.receivedMs < PanelState.heatRequestSentMs);
                heatPullBtn.active = !pending;
                heatPullBtn.label = pending ? "扫描中…" : "拉取热力图";
            }
        }
    }

    /** 任务状态行的内容签名：任务状态、进度、剩余/耗时（秒级）、异常计数、原始回包哈希。 */
    private long taskSignature() {
        long h = 1469598103934665603L;
        h = mix(h, PanelState.task.ordinal());
        h = mix(h, (long) PanelState.percent);
        h = mix(h, PanelState.processed);
        h = mix(h, PanelState.total);
        h = mix(h, PanelState.elapsedNow() / 1000);
        h = mix(h, PanelState.etaMs / 1000);
        h = mix(h, PanelState.errors);
        h = mix(h, PanelState.warnings);
        h = mix(h, PanelState.sessionErrors);
        h = mix(h, PanelState.sessionWarnings);
        String raw = PanelState.taskRawStatus;
        h = mix(h, raw == null ? 0 : raw.hashCode());
        return h;
    }

    private static long mix(long h, long v) {
        h ^= v;
        return h * 1099511628211L;
    }

    private List<Widget.Line> taskLines() {
        List<Widget.Line> out = new ArrayList<>();
        boolean idle = PanelState.task == PanelState.Task.NONE;
        out.add(new Widget.Line("状态：" + taskText(PanelState.task), Theme.TEXT_LIGHT));
        out.add(new Widget.Line("已耗时：" + (idle ? "--" : Theme.fmtDuration(PanelState.elapsedNow())), Theme.TEXT_LIGHT));
        out.add(new Widget.Line("预计剩余：" + (idle ? "--" : Theme.fmtDuration(PanelState.etaMs)), Theme.TEXT_LIGHT));
        // 当前任务计数与会话累计分开：清掉任务后不再显示“异常 N 条”的旧账（报告 P1-18）
        // 这句量词多，英语没有“条”这种量词，整句按语言各写一份，别靠词条拼
        String counts = Lang.english()
                ? "Errors " + PanelState.errors + " · warnings " + PanelState.warnings
                        + " (session total " + PanelState.sessionErrors + "/" + PanelState.sessionWarnings + ")"
                : "异常 " + PanelState.errors + " 条 · 警告 " + PanelState.warnings + " 条"
                        + "（本次会话累计 " + PanelState.sessionErrors + "/" + PanelState.sessionWarnings + "）";
        out.add(new Widget.Line(counts,
                PanelState.errors > 0 ? 0xFFFF7A66 : Theme.TEXT_LIGHT));
        out.add(new Widget.Line("原始回包：" + (PanelState.taskRawStatus == null || PanelState.taskRawStatus.isBlank()
                ? "（还没收到）" : PanelState.taskRawStatus), Theme.BTN_TEXT_OFF));
        return out;
    }

    private List<Widget.Line> setLines() {
        List<Widget.Line> out = new ArrayList<>();
        List<PanelState.SetRec> recs = PanelState.setsSnapshot();
        SimpleDateFormat fmt = HHMMSS;
        for (int i = recs.size() - 1; i >= 0 && out.size() < 40; i--) {
            PanelState.SetRec r = recs.get(i);
            out.add(new Widget.Line(fmt.format(new Date(r.time)) + "  " + r.key + ": "
                    + (r.prev == null ? "(初始)" : r.prev) + " -> " + r.value, Theme.TEXT_LIGHT));
        }
        if (out.isEmpty()) out.add(new Widget.Line("（本次会话还没改过 /cs set）", Theme.BTN_TEXT_OFF));
        return out;
    }

    // ==================== 工具 ====================

    private static String cs() {
        return PrereqStatus.rootCommand == null ? "cs" : PrereqStatus.rootCommand;
    }

    private static String permText() {
        return switch (PrereqStatus.perm) {
            case OPERATOR -> "管理员";
            case READONLY -> "只读";
            default -> "未知";
        };
    }

    private static String taskText(PanelState.Task t) {
        return switch (t) {
            case RUNNING -> "正在生成";
            case PAUSED -> "已暂停";
            case STOPPED -> "已停止（未确认完成）";
            case DONE -> "已完成";
            default -> "空闲（没有正在跑的任务）";
        };
    }

    private static String stamp() {
        return new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date());
    }

    private void exportText(String name, String content) {
        try {
            Path d = ChunkSmithGuiPaths.ensurePanelDir();
            Path f = d.resolve(name);
            Files.writeString(f, content, StandardCharsets.UTF_8);
            toast("已导出：" + f.getFileName());
            PanelState.log(PanelState.Level.INFO, "已导出文件 " + f);
        } catch (IOException e) {
            toast("导出失败：" + e.getMessage());
        }
    }
}
