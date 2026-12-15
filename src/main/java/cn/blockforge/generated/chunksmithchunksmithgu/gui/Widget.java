package cn.blockforge.generated.chunksmithchunksmithgu.gui;

import cn.blockforge.generated.chunksmithchunksmithgu.Lang;
import cn.blockforge.generated.chunksmithchunksmithgu.PanelState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

/**
 * 面板自绘控件集（自然像素风：米色木框按钮、深色槽、绿色分段进度条）。
 * 事件由 PanelScreen 统一路由：先把鼠标换算进虚拟坐标，再逐个命中测试。
 */
public abstract class Widget {
    public int x, y, w, h;
    public boolean visible = true;
    public boolean active = true;

    protected Widget(int x, int y, int w, int h) {
        this.x = x; this.y = y; this.w = w; this.h = h;
    }

    // ==================== 面板变换与裁剪 ====================

    /**
     * 面板是“按固定虚拟分辨率画好，再整体缩放居中”的（translate + scale）。
     * 但 {@link GuiGraphics#enableScissor} 只按窗口的 GUI 缩放换算，完全无视 pose 变换，
     * 直接传虚拟坐标会把裁剪框放错位置：输入框里的字被整行裁掉、日志文字反而溢出框外。
     * 所以 PanelScreen 每帧把当前变换写在这里，开裁剪前先手工换算成 GUI 坐标。
     */
    public static int VIEW_OX = 0, VIEW_OY = 0;
    public static double VIEW_SCALE = 1.0;

    /** 在虚拟坐标下开启裁剪（内部换算成 enableScissor 真正需要的 GUI 坐标）。 */
    protected static void clipOn(GuiGraphics g, int x0, int y0, int x1, int y1) {
        int ax = VIEW_OX + (int) Math.floor(x0 * VIEW_SCALE);
        int ay = VIEW_OY + (int) Math.floor(y0 * VIEW_SCALE);
        int bx = VIEW_OX + (int) Math.ceil(x1 * VIEW_SCALE);
        int by = VIEW_OY + (int) Math.ceil(y1 * VIEW_SCALE);
        g.enableScissor(ax, ay, Math.max(ax + 1, bx), Math.max(ay + 1, by));
    }

    /**
     * 按像素宽度折行：中文逐字断，英文短语优先在空格/斜杠处断。
     * 宁可多占一行，也不让文字跑到框外面去。
     */
    public static List<String> wrap(Font font, String text, int maxW) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) { out.add(""); return out; }
        if (maxW <= 8 || font.width(text) <= maxW) { out.add(text); return out; }
        int start = 0;
        while (start < text.length()) {
            int end = start, wSum = 0, lastBreak = -1;
            while (end < text.length()) {
                char c = text.charAt(end);
                int cw = font.width(String.valueOf(c));
                if (wSum + cw > maxW) break;
                if (c == ' ' || c == ',' || c == '/' || c == '|' || c == '·') lastBreak = end;
                wSum += cw;
                end++;
            }
            if (end >= text.length()) { out.add(text.substring(start)); break; }
            if (lastBreak > start + (end - start) / 2) end = lastBreak + 1;
            if (end <= start) end = start + 1;   // 单字符比整行还宽时至少推进一个字符，防死循环
            out.add(text.substring(start, end));
            start = end;
        }
        if (out.isEmpty()) out.add(text);
        return out;
    }

    public boolean contains(double mx, double my) {
        return visible && mx >= x && mx < x + w && my >= y && my < y + h;
    }

    public abstract void render(GuiGraphics g, int mx, int my, float dt);

    public boolean mouseClicked(double mx, double my, int button) { return false; }
    public boolean mouseReleased(double mx, double my, int button) { return false; }
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) { return false; }
    public boolean mouseScrolled(double mx, double my, double amount) { return false; }
    public boolean keyPressed(int key, int sc, int mod) { return false; }
    public boolean charTyped(char ch, int mod) { return false; }
    public void setFocus(boolean f) { }
    public boolean wantsFocus() { return false; }
    /**
     * 是否真正处于编辑状态（报告 P1-3）。PanelScreen 用它判断挂着的 focus 是否已经"空转"：
     * 输入框按完 Enter、文本区按 Esc 退出单行编辑后，控件自己已经不再接收输入，
     * 但 PanelScreen.focus 还指着它——不清理的话后续所有按键都被吞掉，键盘像卡死一样。
     */
    public boolean isEditing() { return false; }

    // ==================== 按钮 ====================

    public static class Button extends Widget {
        public String label = "";
        public String iconPath = null;       // Icons 里的程序化图标名
        public Runnable onPress = () -> { };
        public int textColor = Theme.BTN_TEXT;
        public boolean stone;                // 石质外观（重置/取消类）
        public boolean cyberLeading;
        public boolean cyberPrimary;
        public boolean hologramPrimary;
        private long pressUntil;

        public Button(int x, int y, int w, int h, String label) {
            super(x, y, w, h);
            this.label = label;
        }

        /**
         * 真正画出来的那串字。基类直接翻译 {@link #label}；
         * 子类（开关、循环按钮）要自己拼状态字，就重写这里，避开片段替换。
         */
        protected String displayText() {
            return Lang.t(label);
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float dt) {
            boolean hov = contains(mx, my) && active;
            boolean down = System.currentTimeMillis() < pressUntil;
            boolean cyber = Theme.cyber(), hologram = Theme.hologram();
            boolean leading = cyber && cyberLeading;
            boolean danger = (cyber || hologram) && textColor == Theme.DANGER;
            if (cyber) CyberTheme.button(g, x, y, w, h, hov, down, active, cyberPrimary, danger);
            else if (hologram) HologramTheme.button(g, x, y, w, h, hov, down, active, hologramPrimary, danger);
            else Theme.buttonFace(g, x, y, w, h, hov, down, active, stone);
            Font fnt = Minecraft.getInstance().font;
            String text = displayText();
            int iconW = iconPath != null ? 11 : 0;
            if (cyber || hologram) {
                int limit = w - 12 - (iconW > 0 ? iconW + 4 : 0);
                if (fnt.width(text) > limit) text = fnt.plainSubstrByWidth(text, Math.max(0, limit - fnt.width("…"))) + "…";
            }
            int total = iconW + (iconW > 0 ? 4 : 0) + fnt.width(text);
            int tx = leading ? x + 8 : x + (w - total) / 2;
            int ty = y + (h - 8) / 2 + (down ? 1 : 0);
            int ink = Theme.buttonInk(stone);
            int off = hologram ? HologramTheme.MUTED : cyber ? CyberTheme.MUTED : Theme.atlas() ? AtlasTheme.SOFT : Theme.BTN_TEXT_OFF;
            int c = !active ? off : danger ? Theme.themed(Theme.DANGER) : cyber && cyberPrimary ? CyberTheme.MINT
                    : hologram && hologramPrimary ? HologramTheme.CYAN
                    : textColor == Theme.BTN_TEXT || stone ? ink : Theme.themed(textColor);
            if (iconPath != null) {
                Icons.draw(g, iconPath, tx, y + (h - iconW) / 2 + (down ? 1 : 0), iconW, cyber || hologram ? c : active ? ink : off);
            }
            g.drawString(fnt, text, tx + iconW + (iconW > 0 ? 4 : 0), ty, c, false);
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            if (contains(mx, my) && active && button == 0) {
                pressUntil = System.currentTimeMillis() + 110;
                playClick();
                onPress.run();
                return true;
            }
            return false;
        }

        static void playClick() {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                mc.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                        net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 1.0F));
            }
        }
    }

    /** 循环选项按钮：方形 >（支持显示名与原始值分离）。 */
    public static class Cycle extends Button {
        public final List<String> options = new ArrayList<>();
        public final List<String> display = new ArrayList<>();
        public int index;
        public Consumer<Integer> onChange = i -> { };
        public String prefix;

        public Cycle(int x, int y, int w, int h, String prefix, List<String> opts, List<String> disp, int initial) {
            super(x, y, w, h, "");
            this.prefix = prefix;
            options.addAll(opts);
            if (disp != null && disp.size() == opts.size()) display.addAll(disp);
            else for (String o : opts) display.add(o);
            index = Math.max(0, Math.min(initial, options.size() - 1));
            syncLabel();
        }

        public Cycle(int x, int y, int w, int h, String prefix, List<String> opts, int initial) {
            this(x, y, w, h, prefix, opts, null, initial);
        }

        public String value() { return options.isEmpty() ? "" : options.get(index); }

        public void syncLabel() {
            if (display.isEmpty()) { label = prefix + "  >"; return; }
            index = Math.max(0, Math.min(index, display.size() - 1));
            label = prefix + display.get(index) + "  >";
        }

        /** 前缀和选项各自翻译，再拼起来画（整串走片段替换容易把选项名切碎）。 */
        @Override
        protected String displayText() {
            if (display.isEmpty()) return Lang.t(prefix) + "  >";
            int i = Math.max(0, Math.min(index, display.size() - 1));
            return Lang.t(prefix) + Lang.t(display.get(i)) + "  >";
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            if (!contains(mx, my) || !active) return false;
            if (options.isEmpty()) return true;   // 空选项列表：吞掉点击但不取模（会除零）
            if (button == 1) index = (index + options.size() - 1) % options.size();
            else if (button == 0) index = (index + 1) % options.size();
            else return false;
            syncLabel();
            playClick();
            onChange.accept(index);
            return true;
        }
    }

    /** 开关按钮。 */
    public static class Toggle extends Button {
        public boolean on;
        public Consumer<Boolean> onChange = b -> { };
        public String name;

        public Toggle(int x, int y, int w, int h, String name, boolean on) {
            super(x, y, w, h, "");
            this.name = name;
            this.on = on;
            syncLabel();
        }

        public void syncLabel() {
            label = name + (on ? "  开" : "  关");
            textColor = on ? Theme.OK : Theme.INK_SOFT;
        }

        /** 名字按语言翻，开/关跟着语言走（中文 开/关，英文 ON/OFF）。 */
        @Override
        protected String displayText() {
            boolean en = Lang.english();
            return Lang.t(name) + "  " + (on ? (en ? "ON" : "开") : (en ? "OFF" : "关"));
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            if (!contains(mx, my) || !active || button != 0) return false;
            on = !on;
            syncLabel();
            playClick();
            onChange.accept(on);
            return true;
        }
    }

    // ==================== 输入类 ====================

    /** 单行输入框（文本 / 整数），支持范围校验。 */
    public static class Field extends Widget {
        public String value;
        public final boolean numeric;
        public long min, max;
        public boolean focused;
        public int caret;
        public Runnable onChanged = () -> { };

        public Field(int x, int y, int w, int h, String initial, boolean numeric, long min, long max) {
            super(x, y, w, h);
            this.value = initial;
            this.numeric = numeric;
            this.min = min; this.max = max;
            this.caret = value.length();
        }

        public static Field num(int x, int y, int w, int h, long v, long min, long max) {
            return new Field(x, y, w, h, String.valueOf(v), true, min, max);
        }
        public static Field str(int x, int y, int w, int h, String v) {
            return new Field(x, y, w, h, v, false, 0, 0);
        }

        public long longValue() {
            try { return Long.parseLong(value.trim()); } catch (Exception e) { return min; }
        }

        public boolean valid() {
            if (!numeric) return value != null && !value.isBlank();
            try {
                long v = Long.parseLong(value.trim());
                return v >= min && v <= max;
            } catch (Exception e) { return false; }
        }

        @Override public boolean wantsFocus() { return active; }
        @Override public void setFocus(boolean f) { this.focused = f; }
        @Override public boolean isEditing() { return focused; }

        @Override
        public void render(GuiGraphics g, int mx, int my, float dt) {
            Theme.slot(g, x, y, w, h);
            if (active && focused) Theme.stroke(g, x - 2, y - 2, x + w + 2, y + h + 2, Theme.focusColor());
            else if (!valid()) Theme.stroke(g, x, y, x + w, y + h, Theme.DANGER);
            Font font = Minecraft.getInstance().font;
            boolean blink = (System.currentTimeMillis() / 500) % 2 == 0;
            String shown = value == null ? "" : value;
            int tw = font.width(shown);
            int offset = 0;
            if (tw > w - 8) {
                int cw = font.width(shown.substring(0, Math.min(caret, shown.length())));
                offset = Math.max(0, Math.min(cw - (w - 10), tw - (w - 8)));
            }
            clipOn(g, x + 2, y + 2, x + w - 2, y + h - 2);
            try {
                g.drawString(font, shown, x + 4 - offset, y + (h - 8) / 2, active ? Theme.TEXT_LIGHT : Theme.BTN_TEXT_OFF, false);
                if (focused && blink) {
                    int cx = x + 4 - offset + font.width(shown.substring(0, Math.min(caret, shown.length())));
                    g.fill(cx, y + 3, cx + 1, y + h - 3, Theme.accent());
                }
            } finally {
                g.disableScissor();
            }
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            if (!active) return false;
            if (contains(mx, my)) {
                focused = true;
                caret = value.length();
                return true;
            }
            focused = false;
            return false;
        }

        @Override
        public boolean keyPressed(int key, int sc, int mod) {
            if (!focused || !active) return false;
            net.minecraft.client.KeyboardHandler kh = Minecraft.getInstance().keyboardHandler;
            if (net.minecraft.client.gui.screens.Screen.isPaste(key)) {
                String clip = kh.getClipboard();
                if (clip != null) insert(clip.replaceAll("\n", " "));
                return true;
            }
            if (net.minecraft.client.gui.screens.Screen.hasControlDown()) return false;
            switch (key) {
                case 259: // backspace
                    if (caret > 0) { value = value.substring(0, caret - 1) + value.substring(Math.min(caret, value.length())); caret--; changed(); }
                    return true;
                case 261: // delete
                    if (caret < value.length()) { value = value.substring(0, caret) + value.substring(caret + 1); changed(); }
                    return true;
                case 263: caret = Math.max(0, caret - 1); return true;   // left
                case 262: caret = Math.min(value.length(), caret + 1); return true; // right
                case 268: caret = 0; return true;                        // home
                case 269: caret = value.length(); return true;           // end
                case 257:                                                 // enter：提交但保留焦点
                    // （报告 P1-3）之前在这里把 focused 置 false，PanelScreen.focus 却还指着本框：
                    // 之后所有按键都被上层"聚焦时一律吞掉"的规则吃掉，直到再按一次 Esc。
                    // 现在 Enter 只做提交，光标留在框里，继续打字不丢。关焦点交给 Esc/点击别处。
                    onChanged.run(); return true;
                default:
                    return false;
            }
        }

        @Override
        public boolean charTyped(char ch, int mod) {
            if (!focused || !active) return false;
            if (ch == 10 || ch == 13) return false;
            if (numeric && !(Character.isDigit(ch) || (ch == '-' && caret == 0))) return false;
            if (value.length() >= 24) return false;
            insert(String.valueOf(ch));
            return true;
        }

        private void insert(String s) {
            value = value.substring(0, Math.min(caret, value.length())) + s + value.substring(Math.min(caret, value.length()));
            caret += s.length();
            changed();
        }

        private void changed() {
            if (value.length() > 24) value = value.substring(0, 24);
            caret = Math.min(caret, value.length());
            onChanged.run();
        }
    }

    /** 多行文本区（命令预览编辑用；整行可编辑）。 */
    public static class TextArea extends Widget {
        public List<String> lines = new ArrayList<>();
        public int editLine = -1;
        public String editBuf = "";
        public int caret;
        public Consumer<List<String>> onEdited = l -> { };
        protected int scroll;

        public TextArea(int x, int y, int w, int h) {
            super(x, y, w, h);
        }

        public void setLines(List<String> ls) {
            lines = new ArrayList<>(ls);
            editLine = -1;
            scroll = 0;
        }

        public String join() { return String.join("\n", lines); }

        @Override public boolean wantsFocus() { return active; }
        @Override public void setFocus(boolean f) { if (!f) editLine = -1; }
        @Override public boolean isEditing() { return editLine >= 0; }

        @Override
        public void render(GuiGraphics g, int mx, int my, float dt) {
            renderBase(g);
            Font font = Minecraft.getInstance().font;
            int lh = 12;
            int visible = Math.max(1, (h - 6) / lh);
            scroll = Math.max(0, Math.min(scroll, lines.size() - visible));
            clipOn(g, x + 2, y + 2, x + w - 2, y + h - 2);
            try {
            for (int i = 0; i < visible && i + scroll < lines.size(); i++) {
                int idx = i + scroll;
                String line = lines.get(idx);
                String shown = line;
                int ty = y + 4 + i * lh;
                if (idx == editLine) {
                    shown = editBuf;
                    g.fill(x + 3, ty - 2, x + w - 4, ty + lh - 2, 0x33D9A441);
                }
                g.drawString(font, shown, x + 6, ty, lineColor(line), false);
                if (idx == editLine && (System.currentTimeMillis() / 500) % 2 == 0) {
                    int cx = x + 6 + font.width(editBuf.substring(0, Math.min(caret, editBuf.length())));
                    g.fill(cx, ty, cx + 1, ty + 9, Theme.accent());
                }
            }
            } finally {
                g.disableScissor();
            }
            drawScrollbar(g, visible);
        }

        /** 命令行的着色：注释灰、trim 红、普通亮。 */
        protected int lineColor(String line) {
            if (line.startsWith("#")) return Theme.BTN_TEXT_OFF;
            if (line.contains("trim")) return Theme.DANGER;
            return 0xFFE8D9AE;
        }

        protected void renderBase(GuiGraphics g) {
            Theme.slot(g, x, y, w, h);
        }

        protected void drawScrollbar(GuiGraphics g, int visible) {
            if (lines.size() > visible) {
                int barH = Math.max(8, h * visible / lines.size());
                int barY = y + (int) ((h - barH) * (scroll / (double) Math.max(1, lines.size() - visible)));
                g.fill(x + w - 3, barY, x + w - 1, barY + barH, Theme.BTN_BORDER);
            }
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            if (!active || !contains(mx, my)) return false;
            Font font = Minecraft.getInstance().font;
            int lh = 12;
            int idx = (int) ((my - y - 4) / lh) + scroll;
            if (idx >= 0 && idx < lines.size()) {
                editLine = idx;
                editBuf = lines.get(idx);
                int acc = 0; caret = 0;
                for (int i = 0; i < editBuf.length(); i++) {
                    acc += font.width(String.valueOf(editBuf.charAt(i)));
                    if (x + 6 + acc > mx) break;
                    caret = i + 1;
                }
            } else {
                editLine = -1;
            }
            return true;
        }

        @Override
        public boolean mouseScrolled(double mx, double my, double amount) {
            if (!contains(mx, my)) return false;
            scroll -= (int) Math.signum(amount) * 2;
            return true;
        }

        @Override
        public boolean keyPressed(int key, int sc, int mod) {
            if (editLine < 0 || !active) return false;
            if (net.minecraft.client.gui.screens.Screen.isPaste(key)) {
                String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
                if (clip != null) {
                    String one = clip.replace("\n", " ");
                    editBuf = editBuf.substring(0, caret) + one + editBuf.substring(caret);
                    caret += one.length();
                    commit(true);
                }
                return true;
            }
            switch (key) {
                case 256 -> { editLine = -1; return true; }              // esc 退出编辑
                case 257, 335 -> {                                        // enter / 小键盘enter
                    editLine = Math.min(lines.size() - 1, editLine + 1);
                    if (editLine >= 0) { editBuf = lines.get(editLine); caret = editBuf.length(); }
                    return true;
                }
                case 259 -> {
                    if (caret > 0) { editBuf = editBuf.substring(0, caret - 1) + editBuf.substring(caret); caret--; commit(true); }
                    return true;
                }
                case 263 -> { caret = Math.max(0, caret - 1); return true; }
                case 262 -> { caret = Math.min(editBuf.length(), caret + 1); return true; }
                case 261 -> {
                    if (caret < editBuf.length()) { editBuf = editBuf.substring(0, caret) + editBuf.substring(caret + 1); commit(true); }
                    return true;
                }
                default -> { return false; }
            }
        }

        @Override
        public boolean charTyped(char ch, int mod) {
            if (editLine < 0 || !active || ch < 32) return false;
            editBuf = editBuf.substring(0, caret) + ch + editBuf.substring(caret);
            caret++;
            commit(true);
            return true;
        }

        private void commit(boolean live) {
            if (editLine >= 0 && editLine < lines.size()) lines.set(editLine, editBuf);
            if (live) onEdited.accept(lines);
        }
    }

    /** 只读滚动文本（日志用），支持逐行颜色，刷新不打断滚动位置。 */
    public static final class Line {
        public final String text; public final int color;
        public Line(String t, int c) { text = t; color = c; }
    }

    public static class ScrollText extends Widget {
        public List<Line> lines = new ArrayList<>();
        /**
         * 是否按面板语言翻译每行。任务页的状态行要翻（那是面板自己写的）；
         * 日志页不翻——里面是服务端的原话和指令，翻了就成了“译制版日志”。
         */
        public boolean translate = false;
        public boolean paper;
        private List<Line> paperRows;
        private int scroll;
        private int lastVisible;

        public ScrollText(int x, int y, int w, int h) {
            super(x, y, w, h);
        }

        /** 更新内容但保留滚动位置（顶部对齐时跟随新内容）。 */
        public void setLines(List<Line> ls) {
            boolean atTop = scroll <= 0;
            lines = ls;
            paperRows = null;
            if (!paper) clampScroll();
            if (atTop) scroll = 0;
        }

        private List<Line> paperRows(Font font) {
            if (paperRows == null) {
                paperRows = new ArrayList<>();
                for (Line ln : lines) {
                    String line = translate ? Lang.t(ln.text) : ln.text;
                    int color = ln.color == Theme.BTN_TEXT_OFF ? AtlasTheme.SOFT
                            : ln.color == Theme.TEXT_LIGHT ? AtlasTheme.INK : 0xFF8E3D2F;
                    for (String seg : wrap(font, line, Math.max(16, w - 12))) {
                        paperRows.add(new Line(seg, color));
                    }
                }
            }
            return paperRows;
        }

        private void clampScroll() {
            int count = paperRows != null ? paperRows.size() : lines.size();
            scroll = Math.max(0, Math.min(scroll, Math.max(0, count - Math.max(1, lastVisible))));
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float dt) {
            boolean onPaper = paper && Theme.atlas();
            if (onPaper) Theme.card(g, x, y, w, h);
            else Theme.slot(g, x, y, w, h);
            Font font = Minecraft.getInstance().font;
            int lh = 12;
            int maxRows = Math.max(1, (h - 6) / lh);
            lastVisible = maxRows;
            List<Line> display = onPaper ? paperRows(font) : lines;
            clampScroll();
            clipOn(g, x + 2, y + 2, x + w - 2, y + h - 2);
            try {
                int innerW = Math.max(16, w - 12);
                int row = 0;
                for (int i = scroll; i < display.size() && row < maxRows; i++) {
                    Line ln = display.get(i);
                    if (onPaper) {
                        g.drawString(font, ln.text, x + 6, y + 4 + row++ * lh, ln.color, false);
                    } else {
                        String line = translate ? Lang.t(ln.text) : ln.text;
                        for (String seg : wrap(font, line, innerW)) {
                            if (row >= maxRows) break;
                            g.drawString(font, seg, x + 6, y + 4 + row++ * lh, Theme.onDark(ln.color), false);
                        }
                    }
                }
            } finally {
                g.disableScissor();
            }
            if (display.size() > maxRows) {
                int barH = Math.max(8, h * maxRows / display.size());
                int barY = y + (int) ((h - barH) * (scroll / (double) (display.size() - maxRows)));
                g.fill(x + w - 3, barY, x + w - 1, barY + barH, onPaper ? AtlasTheme.EDGE : Theme.scrollThumb());
            }
        }

        @Override
        public boolean mouseScrolled(double mx, double my, double amount) {
            if (!contains(mx, my)) return false;
            scroll -= (int) Math.signum(amount) * 3;
            clampScroll();
            return true;
        }
    }

    // ==================== 展示类 ====================

    /** 纯文本标签。 */
    public static class Label extends Widget {
        public String text;
        public final boolean big;
        public int colorOverride = 0;

        public Label(int x, int y, String text, boolean big) {
            super(x, y, 10, big ? 12 : 8);
            this.text = text;
            this.big = big;
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float dt) {
            Font f = Minecraft.getInstance().font;
            int c = colorOverride != 0 ? Theme.themed(colorOverride) : (big ? Theme.paperInk() : Theme.paperLabel());
            // 关掉字体阴影：面板按非整数倍整体缩放，1px 的影子会被放大成看得见的“第二层字”，
            // 中文笔画本来就密，重影一叠特别刺眼（用户反馈图 2 的图例文字）。
            g.drawString(f, Lang.t(text), x, y, c, false);
        }
    }

    /** 参考图样式的进度行卡片：图标 + 名称 + 右侧数值 + 下方绿色条。 */
    public static class RowCard extends Widget {
        public String title;
        public String icon;                              // Icons 名，可 null
        public DoubleSupplier frac;                      // <0 未知
        public Supplier<String> valueText;               // 右上角数值
        public int valueColor = Theme.INK;

        public RowCard(int x, int y, int w, int h, String title, String icon,
                       DoubleSupplier frac, Supplier<String> valueText) {
            super(x, y, w, h);
            this.title = title; this.icon = icon; this.frac = frac; this.valueText = valueText;
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float dt) {
            Font f = Minecraft.getInstance().font;
            Theme.card(g, x, y, w, h);
            if (icon != null) Icons.draw(g, icon, x + 8, y + 8, 16, Theme.atlas() ? AtlasTheme.MOSS : 0xFFFFFFFF);
            g.drawString(f, Lang.t(title), x + 30, y + 6, Theme.paperInk(), false);
            String v = Lang.t(valueText == null ? "" : valueText.get());
            g.drawString(f, v, x + w - 10 - f.width(v), y + 6, valueColor == Theme.INK ? Theme.paperInk() : valueColor, false);
            int bx = x + 30, bw = w - 40;
            int by = y + h - 14;
            double fr = frac == null ? -1 : frac.getAsDouble();
            Theme.progressTrack(g, bx, by, bw, 9);
            if (fr >= 0) {
                int fw = (int) ((bw - 2) * Math.min(1.0, Math.max(0.0, fr)));
                if (fw > 0) Theme.barFill(g, bx + 1, by + 1, fw, 7, Theme.GREEN);
            } else if (Theme.atlas()) {
                // 未收到进度时只画刻线，不把动画误认成真实进度。
                for (int i = 5; i < bw - 4; i += 8) {
                    g.fill(bx + i, by + 3, bx + i + 1, by + 6, AtlasTheme.MOSS_LIGHT);
                }
            } else {
                long t = System.currentTimeMillis() / 40;
                for (int i = 0; i < bw - 2; i += 8) {
                    int cx = (int) ((t + i) % (bw + 24)) - 24;
                    if (cx > 0 && cx < bw - 8) g.fill(bx + 1 + cx, by + 2, bx + 5 + cx, by + 7, 0x6667C23A);
                }
            }
        }
    }

    /** 横向滑条（界面大小用）。拖动即时回调。 */
    public static class Slider extends Widget {
        public int min, max, value, step;
        public Consumer<Integer> onChange = v -> { };
        private boolean dragging;

        public Slider(int x, int y, int w, int h, int min, int max, int value, int step) {
            super(x, y, w, h);
            this.min = min; this.max = max; this.value = value; this.step = step;
        }

        private double frac() { return (value - min) / (double) Math.max(1, max - min); }

        private void setFromMouse(double mx) {
            double fr = (mx - x - 4) / (double) Math.max(1, w - 8);
            fr = Math.max(0, Math.min(1, fr));
            int raw = (int) Math.round(min + fr * (max - min));
            raw = min + Math.round((raw - min) / (float) step) * step;
            int nv = Math.max(min, Math.min(max, raw));
            if (nv != value) { value = nv; onChange.accept(value); }
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float dt) {
            int ty = y + h / 2 - 3;
            Theme.slot(g, x, ty, w, 6);
            int fw = (int) ((w - 4) * frac());
            if (fw > 0) Theme.barFill(g, x + 2, ty + 1, fw, 4, Theme.GREEN);
            int kx = x + 2 + (int) ((w - 12) * frac());
            if (Theme.hologram()) {
                int c = (contains(mx, my) || dragging) && active ? HologramTheme.INK : HologramTheme.CYAN;
                g.fill(kx + 3, ty - 2, kx + 6, ty + 8, c);
                return;
            }
            if (Theme.cyber()) {
                int c = (contains(mx, my) || dragging) && active ? CyberTheme.MINT : CyberTheme.TEAL;
                g.fill(kx + 1, ty - 1, kx + 8, ty + 7, c);
                g.fill(kx + 2, ty - 2, kx + 7, ty + 8, c);
                return;
            }
            if (Theme.atlas()) {
                g.fill(kx + 1, y + 3, kx + 8, y + h - 3, AtlasTheme.MOSS);
                g.fill(kx + 3, y + 1, kx + 6, y + h - 1, AtlasTheme.MOSS);
                if ((contains(mx, my) || dragging) && active) {
                    Theme.stroke(g, kx - 1, y, kx + 10, y + h, AtlasTheme.MOSS_LIGHT);
                }
                return;
            }
            g.fill(kx, y, kx + 9, y + h, Theme.BTN_BORDER);
            g.fill(kx + 1, y + 1, kx + 8, y + h - 1, 0xFF8A5A32);
            g.fill(kx + 2, y + 2, kx + 7, y + 4, 0xFFB07A45);
            g.fill(kx + 2, y + h - 4, kx + 7, y + h - 2, 0x66000000);
            if ((contains(mx, my) || dragging) && active) {
                Theme.stroke(g, kx - 1, y - 1, kx + 10, y + h + 1, Theme.accent());
            }
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            if (!active || button != 0) return false;
            if (contains(mx, my)) {
                dragging = true;
                setFromMouse(mx);
                return true;
            }
            return false;
        }

        @Override
        public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
            if (dragging && button == 0) { setFromMouse(mx); return true; }
            return false;
        }

        @Override
        public boolean mouseReleased(double mx, double my, int button) {
            if (dragging) { dragging = false; return true; }
            return false;
        }
    }

    /** 在扫描窗口内绘制存档状态；图案边线和区块颜色分别显示。 */
    public static class HeatCanvas extends Widget {
        public String dimension;
        public int half;
        private PanelState.HeatData cachedHeat;
        private int gridSize;
        private List<HeatRun> runs = List.of();
        private int missing;
        private record HeatRun(int x0, int x1, int z0, int z1, int color) {}

        public HeatCanvas(int x, int y, int w, int h) { super(x, y, w, h); }

        @Override
        public void render(GuiGraphics g, int mx, int my, float dt) {
            Theme.slot(g, x, y, w, h);
            var heat = PanelState.heat;
            Font f = Minecraft.getInstance().font;
            if (heat == null || !heat.dim.equals(dimension) || heat.halfWindow != half) {
                String s = Lang.t("尚无数据：点右侧 拉取热力图");
                g.drawString(f, s, x + (w - f.width(s)) / 2, y + h / 2 - 4, Theme.BTN_TEXT_OFF, false);
                return;
            }
            int size = Math.min(w - 4, h - 28);
            int left = x + (w - size) / 2, top = y + 4;
            if (heat != cachedHeat) rebuild(heat, size);
            int n = gridSize;
            for (HeatRun r : runs) {
                g.fill(left + r.x0 * size / n, top + r.z0 * size / n,
                        left + r.x1 * size / n, top + r.z1 * size / n, r.color);
            }
            int midX = left + size / 2, midZ = top + size / 2;
            g.fill(midX - 4, midZ, midX + 5, midZ + 1, 0xFFFFFFFF);
            g.fill(midX, midZ - 4, midX + 1, midZ + 5, 0xFFFFFFFF);
            String location = "±" + heat.halfWindow + " " + Lang.t("区块") + "  |  " + heat.dim;
            String counts = Lang.t("已存档") + " " + Theme.fmtCount(heat.chunks.size());
            if (missing >= 0) counts += "  |  " + Lang.t("范围内未存档") + " " + Theme.fmtCount(missing);
            g.drawString(f, f.plainSubstrByWidth(location, w - 8), x + 4, y + h - 22, Theme.TEXT_LIGHT, false);
            g.drawString(f, f.plainSubstrByWidth(counts, w - 8), x + 4, y + h - 11, Theme.TEXT_LIGHT, false);
        }

        private void rebuild(PanelState.HeatData heat, int size) {
            cachedHeat = heat;
            int span = 2 * heat.halfWindow + 1;
            int n = gridSize = Math.min(span, size);
            int[][] cache = new int[n][n];
            int minX = heat.centerX - heat.halfWindow, minZ = heat.centerZ - heat.halfWindow;
            var range = PanelState.heatRange;
            var selection = range == null ? null : PatternMath.selection(range.shape(), heat.centerX, heat.centerZ,
                    range.radius(), range.radius2());
            missing = selection == null ? -1 : 0;
            for (int row = 0; row < n; row++) {
                for (int col = 0; col < n; col++) {
                    int saved = 0, absent = 0, outside = 0;
                    boolean edge = false;
                    for (int z = minZ + row * span / n; z < minZ + (row + 1) * span / n; z++) {
                        for (int x = minX + col * span / n; x < minX + (col + 1) * span / n; x++) {
                            boolean exists = heat.chunks.contains(PanelState.pos(x, z));
                            boolean inside = selection != null && selection.contains(x, z);
                            if (inside) {
                                if (exists) saved++;
                                else absent++;
                                edge |= !selection.contains(x - 1, z) || !selection.contains(x + 1, z)
                                        || !selection.contains(x, z - 1) || !selection.contains(x, z + 1);
                            } else if (exists) outside++;
                        }
                    }
                    if (selection != null) missing += absent;
                    cache[row][col] = edge ? 0xFFFFD774 : absent > 0 ? heatColor(absent, saved)
                            : saved > 0 ? 0xFF7BC950 : outside > 0 ? 0xFF77786B : 0;
                }
            }
            List<HeatRun> merged = new ArrayList<>();
            for (int z = 0; z < n; z++) {
                for (int c = 0; c < n;) {
                    int color = cache[z][c], end = c + 1;
                    while (end < n && cache[z][end] == color) end++;
                    if (color != 0) merged.add(new HeatRun(c, end, z, z + 1, color));
                    c = end;
                }
            }
            runs = merged;
        }

        private static int heatColor(int absent, int saved) {
            // 混合格至少保留部分金色，不会被单个已存档区块涂成全绿。
            int mix = Math.max(2, (4 * absent + (absent + saved) / 2) / (absent + saved));
            int red = (0x7B * (4 - mix) + 0xD9 * mix) / 4;
            int green = (0xC9 * (4 - mix) + 0x9E * mix) / 4;
            int blue = (0x50 * (4 - mix) + 0x39 * mix) / 4;
            return 0xFF000000 | red << 16 | green << 8 | blue;
        }
    }
}
