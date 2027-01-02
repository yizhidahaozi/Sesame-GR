package io.github.Dragon813.sesame.util;

import java.util.Calendar;
import java.util.Random;
import java.util.UUID;

import io.github.Dragon813.sesame.data.RuntimeInfo;

public class RandomUtil {
    private static final Random rnd = new Random();
    
    public static int delay() {
        return nextInt(100, 300);
    }

    /**
     * 随机错峰时刻判断（每天一次类模块用）。
     *
     * 背景：全局只有一个调度时钟（execAtTimeList/checkInterval），所有"每天一次类"模块
     * （养绿植/挖金豆/玩赚签到等）会被总时钟在同一时刻集体唤醒一起跑，形成"固定时间、批量、
     * 全量"的机器人特征，容易触发 1009 风控。
     *
     * 本方法给每个模块分配一个"当天随机执行时刻"：首次调用时在 [startHour,endHour] 小时内
     * 随机一个时刻（精确到分钟）存入 RuntimeInfo，当天未到该时刻就返回 false，由调度器下一轮
     * 再唤醒判断；跨天自动重算。这样每个模块每天错峰执行，且时刻每天随机、不再固定。
     *
     * @param flagKey   RuntimeInfo 键，建议用 "模块名::staggerTime" 区分各模块
     * @param startHour 随机窗口起始小时（含）
     * @param endHour   随机窗口结束小时（含）
     * @return 当天是否已到该模块的随机执行时刻
     */
    public static boolean reachStaggerTime(String flagKey, int startHour, int endHour) {
        if (startHour < 0 || endHour > 23 || startHour > endHour) {
            return true;
        }
        long now = System.currentTimeMillis();
        long target = RuntimeInfo.getInstance().getLong(flagKey, 0L);
        if (target <= 0 || !isSameDay(target, now)) {
            Calendar c = Calendar.getInstance();
            c.set(Calendar.HOUR_OF_DAY, startHour);
            c.set(Calendar.MINUTE, 0);
            c.set(Calendar.SECOND, 0);
            c.set(Calendar.MILLISECOND, 0);
            long start = c.getTimeInMillis();
            int spanMin = (endHour - startHour + 1) * 60;
            target = start + nextInt(0, spanMin) * 60_000L;
            RuntimeInfo.getInstance().put(flagKey, target);
        }
        return now >= target;
    }

    private static boolean isSameDay(long a, long b) {
        Calendar ca = Calendar.getInstance();
        ca.setTimeInMillis(a);
        Calendar cb = Calendar.getInstance();
        cb.setTimeInMillis(b);
        return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR)
                && ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR);
    }

    /**
     * 重尾分布拟人延时（温和档）：
     * 约 70% 概率 1~4 秒、22% 概率 5~12 秒、8% 概率 20~40 秒。
     * 模拟真人偶尔停顿（看消息、切应用），打破固定间隔的周期性，降低风控识别率。
     * 返回毫秒数，调用方用 TimeUtil.sleep(RandomUtil.humanDelay()) 即可。
     */
    public static int humanDelay() {
        int r = rnd.nextInt(100);
        if (r < 70) {
            return nextInt(1000, 4000);
        } else if (r < 92) {
            return nextInt(5000, 12000);
        } else {
            return nextInt(20000, 40000);
        }
    }
    
    public static int nextInt(int min, int max) {
        if (min >= max) return min;
        // 修复边界问题：确保max > min
        if (max - min <= 0) {
            return min;
        }
        return rnd.nextInt(max - min) + min;
    }
    
    public static long nextLong() {
        return rnd.nextLong();
    }
    
    public static long nextLong(long min, long max) {
        if (min >= max) return min;
        long o = max - min;
        return rnd.nextLong() % o + min;
    }
    
    public static double nextDouble() {
        return rnd.nextDouble();
    }
    
    public static String getRandom(int len) {
        StringBuilder rs = new StringBuilder();
        for (int i = 0; i < len; i++) {
            rs.append(rnd.nextInt(10));
        }
        return rs.toString();
    }
    
    public static String getRandomString(int length) {
        String str = "abcdefghijklmnopqrstuvwxyz0123456789";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < length; i++) {
            int number = rnd.nextInt(36);
            sb.append(str.charAt(number));
        }
        return sb.toString();
    }
    
    public static String getRandomUUID() {
        return UUID.randomUUID().toString();
    }
}
