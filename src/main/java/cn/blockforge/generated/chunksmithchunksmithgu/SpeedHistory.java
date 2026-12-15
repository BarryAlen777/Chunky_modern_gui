package cn.blockforge.generated.chunksmithchunksmithgu;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;

/** 实际进度回包的速度样本；同一秒留最后一个，时间窗不补造数据。 */
public final class SpeedHistory {
    public static final long WINDOW_MS = 60_000L;
    public record Sample(long time, double rate, int segment) {}
    public record Scale(double top, double peak) {
        public boolean offScale(double rate) { return rate > top; }
        public double height(double rate) { return Math.min(rate, top) / top; }
    }

    public static final Scale EMPTY_SCALE = new Scale(4, 0);
    private final ArrayDeque<Sample> samples = new ArrayDeque<>();
    private List<Sample> snapshot = List.of();
    private int segment;
    private int scaleFrom = -1, scaleTo;
    private Scale scale = EMPTY_SCALE;

    public void add(long now, double rate) {
        if (!Double.isFinite(rate) || rate < 0) return;
        Sample last = samples.peekLast();
        if (last != null && now < last.time()) clear(); // 本机时间向后拨过
        last = samples.peekLast();
        if (last != null && last.segment() == segment && last.time() / 1000 == now / 1000) samples.removeLast();
        samples.addLast(new Sample(now, rate, segment));
        trim(now);
        // 限制同一秒内多次暂停/切换的极端情况。
        while (samples.size() > 120) samples.removeFirst();
        snapshot = List.copyOf(samples);
        scaleFrom = -1;
    }

    public void breakLine() { segment++; }

    public List<Sample> samples() { return snapshot; }

    public Sample latest() { return samples.peekLast(); }

    public Scale scale(long start, long end) {
        int from = 0, to = snapshot.size();
        while (from < to && snapshot.get(from).time() < start) from++;
        while (to > from && snapshot.get(to - 1).time() > end) to--;
        if (from == to) return EMPTY_SCALE;
        if (from == scaleFrom && to == scaleTo) return scale;

        double[] rates = new double[to - from];
        for (int i = from; i < to; i++) rates[i - from] = snapshot.get(i).rate();
        Arrays.sort(rates);
        double peak = rates[rates.length - 1], upper = peak;
        // 取窗口内较高的日常速度做参照；保留普通波动，只限制远超参照的孤立尖峰。
        int firstPositive = 0;
        while (firstPositive < rates.length && rates[firstPositive] == 0) firstPositive++;
        int positiveCount = rates.length - firstPositive;
        if (positiveCount >= 3) {
            // 真实的零速照常画，但不参与判断正速度的尖峰。
            int reference = firstPositive + (int) Math.ceil((positiveCount - 1) * 0.75) - 1;
            double limit = rates[reference] * 3;
            int i = rates.length - 1;
            while (rates[i] > limit) i--;
            upper = rates[i];
        }
        // 留出一点顶部空间，并让中线、顶线都落在整数刻度。
        double step = Math.max(4, Math.pow(10, Math.floor(Math.log10(Math.max(upper, 1)))) / 5);
        double top = Math.max(4, Math.ceil(upper / step * 1.1) * step);
        scaleFrom = from;
        scaleTo = to;
        return scale = new Scale(Double.isFinite(top) ? top : Double.MAX_VALUE, peak);
    }

    public void clear() {
        samples.clear();
        snapshot = List.of();
        segment = 0;
        scaleFrom = -1;
    }

    private void trim(long end) {
        // 留最后一个读数：暂停很久或长期未更新时仍可显示它，但不把旧点画进时间窗。
        while (samples.size() > 1 && samples.getFirst().time() < end - WINDOW_MS) samples.removeFirst();
    }
}
