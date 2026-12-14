package cn.blockforge.generated.chunksmithchunksmithgu;

/** 只保存稳定的主题 ID，和显示语言、枚举顺序无关。 */
public enum PanelStyle {
    NATURAL("natural", "自然像素"),
    ATLAS("atlas", "群系地图册"),
    CYBER("cyber", "赛博夜城"),
    HOLOGRAM("hologram", "全息投影");

    private final String id;
    private final String label;

    PanelStyle(String id, String label) {
        this.id = id;
        this.label = label;
    }

    public String id() { return id; }
    public String label() { return label; }

    public static PanelStyle fromId(String id) {
        for (PanelStyle style : values()) {
            if (style.id.equals(id)) return style;
        }
        return NATURAL;
    }
}
