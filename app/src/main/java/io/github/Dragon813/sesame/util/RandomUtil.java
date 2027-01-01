package io.github.Dragon813.sesame.util;

import java.util.Random;
import java.util.UUID;

public class RandomUtil {
    private static final Random rnd = new Random();
    
    public static int delay() {
        return nextInt(100, 300);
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
