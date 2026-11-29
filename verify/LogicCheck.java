package com.unlimitedlevels.display;

import com.unlimitedlevels.config.Settings;
import com.unlimitedlevels.data.DataStore;
import com.unlimitedlevels.data.PlayerData;
import com.unlimitedlevels.level.LevelManager;
import com.unlimitedlevels.util.Messages;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.Charset;
import java.util.UUID;

/**
 * 离线逻辑校验（不打包进插件）。用 javac/java 直接跑：
 *   java -cp target/classes;spigot-api.jar;snakeyaml.jar com.unlimitedlevels.display.LogicCheck &lt;config.yml&gt;
 */
public final class LogicCheck {

    private static int failed = 0;

    public static void main(String[] args) throws Exception {
        File configFile = new File(args.length > 0 ? args[0] : "src/main/resources/config.yml");

        // ---------- 1. 配置解析（显式 UTF-8） ----------
        YamlConfiguration yaml = new YamlConfiguration();
        InputStreamReader reader = new InputStreamReader(new FileInputStream(configFile), Charset.forName("UTF-8"));
        try {
            yaml.load(reader);
        } finally {
            reader.close();
        }
        Settings settings = new Settings();
        settings.reload(yaml);

        check("base-exp", 100L, settings.baseExp);
        check("exp-multiplier", 1.08D, settings.expMultiplier);
        check("max-level", -1, settings.maxLevel);
        check("exp-increment 默认值", 0L, settings.expIncrement);
        check("level-up-message 默认值", true, settings.levelUpMessage);
        check("hide-vanilla-display 默认值", false, settings.hideVanillaDisplay);
        check("hide-vanilla-bar", true, settings.hideVanillaBar);
        check("display mode", Settings.DisplayMode.ACTIONBAR, settings.displayMode);
        check("bar length", 20, settings.barLength);
        check("action-bar lines", 2, settings.actionBarLines.size());
        check("scoreboard lines", 4, settings.scoreboardLines.size());
        check("info lines", 5, settings.getInfoLines().size());

        String noPerm = settings.rawMessage("no-permission", "<missing>");
        check("中文消息未被乱码", true, noPerm.contains("权限") && !noPerm.contains("\uFFFD"));
        System.out.println("   [info] no-permission = " + noPerm);

        // ---------- 2. 经验公式 ----------
        LevelManager manager = new LevelManager(null, settings, null, new Messages(settings));
        check("requiredExp(0)", 100L, manager.requiredExp(0));
        check("requiredExp(1)", 108L, manager.requiredExp(1));
        check("requiredExp(2)", 117L, manager.requiredExp(2));
        check("requiredExp(30) > requiredExp(29)", true, manager.requiredExp(30) > manager.requiredExp(29));

        // ---------- 2.1 线性递增：每级要的经验 +10 ----------
        Settings linear = new Settings();
        linear.reload(yaml);
        linear.baseExp = 100L;
        linear.expIncrement = 10L;
        linear.expMultiplier = 1.0D;
        LevelManager linearManager = new LevelManager(null, linear, null, new Messages(linear));
        check("每级+10: 0→1 需 100", 100L, linearManager.requiredExp(0));
        check("每级+10: 1→2 需 110", 110L, linearManager.requiredExp(1));
        check("每级+10: 2→3 需 120", 120L, linearManager.requiredExp(2));
        check("每级+10: 100→101 需 1100", 1100L, linearManager.requiredExp(100));
        LevelManager.Progression lp = linearManager.advance(0, 0L, 330L);
        check("每级+10: 330 经验正好到 3 级", 3, lp.level);
        check("每级+10: 330 经验余 0", 0L, lp.exp);

        // 线性 + 指数叠加
        Settings mixed = new Settings();
        mixed.reload(yaml);
        mixed.baseExp = 100L;
        mixed.expIncrement = 10L;
        mixed.expMultiplier = 1.1D;
        LevelManager mixedManager = new LevelManager(null, mixed, null, new Messages(mixed));
        check("叠加: 0→1 需 100", 100L, mixedManager.requiredExp(0));
        check("叠加: 1→2 需 121", 121L, mixedManager.requiredExp(1));
        check("叠加: 2→3 需 145", 145L, mixedManager.requiredExp(2));

        // ---------- 3. 升级推导 ----------
        LevelManager.Progression p = manager.advance(0, 0L, 1000L);
        System.out.println("   [info] advance(0,0,1000) -> level=" + p.level + " exp=" + p.exp);
        check("advance 1000 经验升到 7 级", 7, p.level);
        check("advance 剩余经验", 107L, p.exp);

        LevelManager.Progression big = manager.advance(0, 0L, 100000000L);
        System.out.println("   [info] advance(0,0,1e8) [指数模式] -> level=" + big.level + " exp=" + big.exp);
        check("指数模式下经验需求递增", true, manager.requiredExp(big.level) > manager.requiredExp(0));

        // 线性模式（exp-multiplier: 1.0）下验证可突破原版 32767 级上限
        Settings flat = new Settings();
        flat.reload(yaml);
        flat.expMultiplier = 1.0D;
        LevelManager flatManager = new LevelManager(null, flat, null, new Messages(flat));
        LevelManager.Progression huge = flatManager.advance(0, 0L, 10000000L);
        System.out.println("   [info] advance(0,0,1e7) [线性模式] -> level=" + huge.level + " exp=" + huge.exp);
        check("线性模式每级固定 100 经验", 100L, flatManager.requiredExp(999999));
        check("突破原版 32767 级上限", 100000, huge.level);
        check("等级确实超过 32767", true, huge.level > 32767);

        // ---------- 3.5 999 万级（等级用 int 存，理论上限 21.47 亿） ----------
        Settings million = new Settings();
        million.reload(yaml);
        million.baseExp = 100L;
        million.expIncrement = 10L;
        million.expMultiplier = 1.0D;
        million.maxLevel = 9990000;
        LevelManager millionManager = new LevelManager(null, million, null, new Messages(million));

        check("999万上限前一级每级需 99,900,090 经验", 99900090L, millionManager.requiredExp(9989999));
        check("满级那级 requiredExp 返回 0", 0L, millionManager.requiredExp(9990000));

        final long targetLevel = 9990000L;
        final long totalToMax = targetLevel * 100L + 10L * targetLevel * (targetLevel - 1L) / 2L;
        long startNs = System.nanoTime();
        LevelManager.Progression millionResult = millionManager.advance(0, 0L, totalToMax);
        long costMs = (System.nanoTime() - startNs) / 1000000L;
        check("一次给够经验直达 999 万级", 9990000, millionResult.level);
        check("满级后经验为 0", 0L, millionResult.exp);
        check("999 万级单次推导 < 50ms", true, costMs < 50L);
        System.out.println("   [info] 999万级推导耗时 " + costMs + " ms，累计经验 " + totalToMax);

        LevelManager.Progression oneShort = millionManager.advance(0, 0L, totalToMax - 1L);
        check("差 1 点经验停在前一级", 9989999, oneShort.level);

        LevelManager.Progression over = millionManager.advance(0, 0L, totalToMax * 3L);
        check("超过上限仍夹在 999 万", 9990000, over.level);
        check("超上限后经验为 0", 0L, over.exp);

        // 固定值模式（exp-increment = 0）同样走快速路径
        Settings flatBig = new Settings();
        flatBig.reload(yaml);
        flatBig.baseExp = 100L;
        flatBig.expIncrement = 0L;
        flatBig.expMultiplier = 1.0D;
        flatBig.maxLevel = 9990000;
        LevelManager flatBigManager = new LevelManager(null, flatBig, null, new Messages(flatBig));
        long flatStart = System.nanoTime();
        LevelManager.Progression flatResult = flatBigManager.advance(0, 0L, 100L * 9990000L);
        long flatMs = (System.nanoTime() - flatStart) / 1000000L;
        check("固定值模式直达 999 万级", 9990000, flatResult.level);
        check("固定值模式 < 50ms", true, flatMs < 50L);
        System.out.println("   [info] 固定值模式 999万级推导耗时 " + flatMs + " ms");

        // ---------- 3.6 溢出回归：等级接近 int 上限时不能死循环 ----------
        Settings extreme = new Settings();
        extreme.reload(yaml);
        extreme.baseExp = 10L;
        extreme.expIncrement = 10L;
        extreme.expMultiplier = 1.0D;
        extreme.maxLevel = -1;
        LevelManager extremeManager = new LevelManager(null, extreme, null, new Messages(extreme));

        long t1 = System.nanoTime();
        LevelManager.Progression maxResult = extremeManager.advance(Integer.MAX_VALUE, 0L, 100L);
        long cost1 = (System.nanoTime() - t1) / 1000000L;
        check("MAX_VALUE 等级不会卡死（<1000ms）", true, cost1 < 1000L);
        check("MAX_VALUE 等级被夹到硬上限", LevelManager.MAX_LEVEL, maxResult.level);
        System.out.println("   [info] advance(MAX_VALUE) 耗时 " + cost1 + " ms -> level=" + maxResult.level);

        long t2 = System.nanoTime();
        LevelManager.Progression nearCap = extremeManager.advance(2000000000, 0L, 1000000L);
        long cost2 = (System.nanoTime() - t2) / 1000000L;
        check("20 亿级推导不会卡死（<1000ms）", true, cost2 < 1000L);
        check("20 亿级结果不超过硬上限", true, nearCap.level <= LevelManager.MAX_LEVEL);
        System.out.println("   [info] advance(2e9) 耗时 " + cost2 + " ms -> level=" + nearCap.level);

        // ---------- 4. 等级上限 ----------
        Settings capped = new Settings();
        capped.reload(yaml);
        capped.maxLevel = 10;
        LevelManager cappedManager = new LevelManager(null, capped, null, new Messages(capped));
        LevelManager.Progression cappedResult = cappedManager.advance(0, 0L, Long.MAX_VALUE / 2);
        check("max-level=10 时封顶", 10, cappedResult.level);
        check("封顶后经验清零", 0L, cappedResult.exp);
        check("requiredExp(10) 满级返回 0", 0L, cappedManager.requiredExp(10));

        // ---------- 5. 百分比 ----------
        PlayerData data = new PlayerData(UUID.randomUUID(), "Tester");
        data.setLevel(0);
        data.setExp(50L);
        check("percent 50/100", 50, manager.percent(data));
        data.setExp(100L);
        check("percent 满格", 100, manager.percent(data));

        // ---------- 6. 侧边栏切分 & 颜色续接 ----------
        String line = ChatColorOf("&e等级: &f1,234,567 &7/ &a9,999,999");
        String[] parts = ScoreboardDisplay.split(line);
        check("侧边栏前缀 <= 16", true, parts[0].length() <= 16);
        check("侧边栏后缀 <= 16", true, parts[1].length() <= 16);
        check("侧边栏后缀续接颜色", true, parts[1].startsWith("\u00A7"));
        System.out.println("   [info] split -> [" + parts[0] + "] [" + parts[1] + "]");

        String[] shortLine = ScoreboardDisplay.split("&aOK");
        check("短行不切分", 0, shortLine[1].length());

        // ---------- 7. 占位符替换 ----------
        String replaced = Messages.replace("&e等级 &6%level% &7| &a%exp%",
                "%level%", "12345", "%exp%", "678");
        check("占位符替换", true, replaced.contains("12345") && replaced.contains("678") && !replaced.contains("%"));

        // ---------- 8. 新增的接管模式配置 ----------
        check("bar-mode 默认解析", Settings.BarMode.HIDDEN, settings.barMode);
        check("xp-flow 默认解析", Settings.XpFlow.INTERCEPT, settings.xpFlow);
        check("manage-exp-bar 解析", true, settings.hideVanillaBar);

        // ---------- 9. MIRROR 模式：把自定义等级写进原版经验条 ----------
        Settings mirror = new Settings();
        mirror.reload(yaml);
        mirror.barMode = Settings.BarMode.MIRROR;
        mirror.displayMode = Settings.DisplayMode.NONE;
        mirror.expMultiplier = 1.0D; // 线性，方便核对比例

        DataStore store = new DataStore(null);
        LevelManager mirrorManager = new LevelManager(null, mirror, store, new Messages(mirror));
        DisplayManager display = new DisplayManager(null, mirror, store, mirrorManager, null, new Messages(mirror));

        int[] level = new int[]{0};
        float[] exp = new float[]{0.0F};
        int[] total = new int[]{0};
        Player player = fakePlayer("Tester", UUID.randomUUID(), level, exp, total);
        PlayerData mirrorData = store.get(player);
        mirrorData.setLevel(100000);   // 远超原版"上限"
        mirrorData.setExp(75L);

        display.syncVanillaBar(player, mirrorData);
        check("MIRROR 写入等级 100000", 100000, level[0]);
        check("MIRROR 写入进度 0.75", 0.75F, exp[0]);
        check("MIRROR 原版经验总量归零", 0, total[0]);
        check("barProgress = 0.75", 0.75F, display.barProgress(mirrorData));

        mirrorData.setExp(0L);
        check("barProgress 下边界", 0.0F, display.barProgress(mirrorData));
        mirrorData.setExp(9999L);
        check("barProgress 封顶 0.9999", 0.9999F, display.barProgress(mirrorData));
        check("经验条永不等于 1.0（否则原版会误判升级）", true, display.barProgress(mirrorData) < 1.0F);

        mirror.maxLevel = 100000;
        check("满级时经验条仍然 < 1.0", true, display.barProgress(mirrorData) < 1.0F);
        check("满级时经验条接近满格", 0.9999F, display.barProgress(mirrorData));

        System.out.println();
        if (failed == 0) {
            System.out.println("ALL CHECKS PASSED");
        } else {
            System.out.println(failed + " CHECK(S) FAILED");
            System.exit(1);
        }
    }

    /** 简易颜色翻译，避免直接依赖 Bukkit 运行时。 */
    private static String ChatColorOf(String input) {
        return input.replace('&', '\u00A7');
    }

    /**
     * 用动态代理伪造一个 Player，只实现 syncVanillaBar 会用到的那几个方法，
     * 这样不用开服务端也能验证「等级/进度是否被正确写进原版经验条」。
     */
    private static Player fakePlayer(final String name, final UUID uuid,
                                     final int[] level, final float[] exp, final int[] total) {
        InvocationHandler handler = new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) {
                String methodName = method.getName();
                if (methodName.equals("getUniqueId")) {
                    return uuid;
                }
                if (methodName.equals("getName")) {
                    return name;
                }
                if (methodName.equals("isOnline")) {
                    return Boolean.TRUE;
                }
                if (methodName.equals("getLevel")) {
                    return Integer.valueOf(level[0]);
                }
                if (methodName.equals("setLevel")) {
                    level[0] = ((Integer) args[0]).intValue();
                    return null;
                }
                if (methodName.equals("getExp")) {
                    return Float.valueOf(exp[0]);
                }
                if (methodName.equals("setExp")) {
                    exp[0] = ((Float) args[0]).floatValue();
                    return null;
                }
                if (methodName.equals("getTotalExperience")) {
                    return Integer.valueOf(total[0]);
                }
                if (methodName.equals("setTotalExperience")) {
                    total[0] = ((Integer) args[0]).intValue();
                    return null;
                }
                return defaultValue(method.getReturnType());
            }
        };
        return (Player) Proxy.newProxyInstance(LogicCheck.class.getClassLoader(),
                new Class<?>[]{Player.class}, handler);
    }

    private static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive()) {
            return null;
        }
        if (type == boolean.class) {
            return Boolean.FALSE;
        }
        if (type == char.class) {
            return Character.valueOf('\0');
        }
        if (type == byte.class) {
            return Byte.valueOf((byte) 0);
        }
        if (type == short.class) {
            return Short.valueOf((short) 0);
        }
        if (type == int.class) {
            return Integer.valueOf(0);
        }
        if (type == long.class) {
            return Long.valueOf(0L);
        }
        if (type == float.class) {
            return Float.valueOf(0.0F);
        }
        if (type == double.class) {
            return Double.valueOf(0.0D);
        }
        return null;
    }

    private static void check(String name, Object expected, Object actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        if (!ok) {
            failed++;
            System.out.println("[FAIL] " + name + " -> expected=" + expected + " actual=" + actual);
        } else {
            System.out.println("[ OK ] " + name + " = " + actual);
        }
    }
}
