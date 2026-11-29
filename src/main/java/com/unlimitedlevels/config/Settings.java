package com.unlimitedlevels.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 插件的全部可配置项。允许热重载：调用 {@link #reload(FileConfiguration)} 原地更新，
 * 因此各组件持有的 Settings 实例始终有效。
 */
public final class Settings {

    public enum DisplayMode {
        ACTIONBAR, SCOREBOARD, BOTH, NONE
    }

    /** 原版经验条的接管方式。 */
    public enum BarMode {
        /** 压成空槽：服务端原版等级/经验永远为 0，靠 ActionBar / 侧边栏显示。 */
        HIDDEN,
        /** 镜像：把自定义等级/进度写进原版等级与经验条，玩家直接用原版经验条看等级。 */
        MIRROR
    }

    /** 原版经验收益的处理方式。 */
    public enum XpFlow {
        /** 拦截：把 PlayerExpChangeEvent 的数值读走后清零。 */
        INTERCEPT,
        /** 放行：先让原版经验正常生效，再在 MONITOR 读取最终数值并同步回来。
         *  这样 AttributePlus / ItemLoreStats 等插件的经验加成（无论监听优先级）都能生效。 */
        PASSTHROUGH
    }

    // leveling
    public long baseExp = 100L;
    public long expIncrement = 0L;
    public double expMultiplier = 1.08D;
    public int maxLevel = -1;
    public long maxExpPerLevel = 0L;
    public double xpGainMultiplier = 1.0D;
    public boolean levelUpSound = true;
    public boolean levelUpMessage = true;

    // vanilla
    public boolean hideVanillaBar = true;
    public BarMode barMode = BarMode.HIDDEN;
    /** MIRROR 模式下：服务端保留真实等级，但客户端看不到等级数字与经验条。 */
    public boolean hideVanillaDisplay = false;
    public XpFlow xpFlow = XpFlow.INTERCEPT;
    public boolean zeroDeathDrop = true;
    public boolean enchantCost = false;
    public int enforceIntervalTicks = 20;
    public boolean blockVanillaXpCommand = true;
    public String resourcePack = "";

    // display
    public DisplayMode displayMode = DisplayMode.ACTIONBAR;
    public int displayIntervalTicks = 10;
    public boolean groupDigits = true;
    public List<String> actionBarLines = new ArrayList<String>();
    public String scoreboardTitle = "&6&l等级信息";
    public List<String> scoreboardLines = new ArrayList<String>();
    public int barLength = 20;
    public String barSymbol = "|";
    public String barFilledColor = "&a";
    public String barEmptyColor = "&7";

    // storage
    public int autosaveMinutes = 5;

    private final Map<String, String> messages = new HashMap<String, String>();
    private List<String> infoLines = new ArrayList<String>();

    public void reload(FileConfiguration config) {
        baseExp = config.getLong("leveling.base-exp", 100L);
        if (baseExp < 1L) {
            baseExp = 1L;
        }
        expIncrement = config.getLong("leveling.exp-increment", 0L);
        expMultiplier = config.getDouble("leveling.exp-multiplier", 1.08D);
        if (expMultiplier < 1.0D) {
            expMultiplier = 1.0D;
        }
        maxLevel = config.getInt("leveling.max-level", -1);
        maxExpPerLevel = config.getLong("leveling.max-exp-per-level", 0L);
        xpGainMultiplier = config.getDouble("leveling.xp-gain-multiplier", 1.0D);
        levelUpSound = config.getBoolean("leveling.level-up-sound", true);
        levelUpMessage = config.getBoolean("leveling.level-up-message", true);

        hideVanillaBar = config.getBoolean("vanilla.manage-exp-bar",
                config.getBoolean("vanilla.hide-vanilla-bar", true));
        barMode = parseEnum(BarMode.class, config.getString("vanilla.bar-mode", "HIDDEN"), BarMode.HIDDEN);
        hideVanillaDisplay = config.getBoolean("vanilla.hide-vanilla-display", false);
        xpFlow = parseEnum(XpFlow.class, config.getString("vanilla.xp-flow", "INTERCEPT"), XpFlow.INTERCEPT);
        zeroDeathDrop = config.getBoolean("vanilla.zero-death-drop", true);
        enchantCost = config.getBoolean("vanilla.enchant-cost", false);
        enforceIntervalTicks = Math.max(1, config.getInt("vanilla.enforce-interval-ticks", 20));
        blockVanillaXpCommand = config.getBoolean("vanilla.block-vanilla-xp-command", true);
        resourcePack = config.getString("vanilla.resource-pack", "");

        displayMode = parseMode(config.getString("display.mode", "ACTIONBAR"));
        displayIntervalTicks = Math.max(1, config.getInt("display.interval-ticks", 10));
        groupDigits = config.getBoolean("display.group-digits", true);
        actionBarLines = copyOf(config.getStringList("display.action-bar"),
                Collections.singletonList("&e等级 &6%level% &8| &a%exp%&7/&a%required% &8(&b%percent%%&8)"));
        scoreboardTitle = config.getString("display.scoreboard.title", "&6&l等级信息");
        scoreboardLines = copyOf(config.getStringList("display.scoreboard.lines"),
                Collections.singletonList("&e等级: &f%level%"));
        barLength = Math.max(1, Math.min(64, config.getInt("display.bar.length", 20)));
        barSymbol = config.getString("display.bar.symbol", "|");
        barFilledColor = config.getString("display.bar.filled-color", "&a");
        barEmptyColor = config.getString("display.bar.empty-color", "&7");

        autosaveMinutes = Math.max(0, config.getInt("storage.autosave-minutes", 5));

        messages.clear();
        ConfigurationSection section = config.getConfigurationSection("messages");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                if (section.isList(key)) {
                    continue;
                }
                String value = section.getString(key);
                if (value != null) {
                    messages.put(key.toLowerCase(Locale.ROOT), value);
                }
            }
        }
        infoLines = copyOf(config.getStringList("messages.info-lines"),
                Collections.singletonList("&e等级: &f%level%"));
    }

    private static DisplayMode parseMode(String raw) {
        return parseEnum(DisplayMode.class, raw, DisplayMode.ACTIONBAR);
    }

    /** 不区分大小写地解析枚举，失败时返回默认值（不会因为配置写错而崩掉插件）。 */
    private static <E extends Enum<E>> E parseEnum(Class<E> type, String raw, E fallback) {
        if (raw == null) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return fallback;
        }
    }

    private static List<String> copyOf(List<String> source, List<String> fallback) {
        if (source == null || source.isEmpty()) {
            return new ArrayList<String>(fallback);
        }
        return new ArrayList<String>(source);
    }

    /** 取一条消息原文（未翻译颜色），找不到时返回默认值。 */
    public String rawMessage(String key, String def) {
        String value = messages.get(key.toLowerCase(Locale.ROOT));
        return value == null ? def : value;
    }

    public List<String> getInfoLines() {
        return Collections.unmodifiableList(infoLines);
    }
}
