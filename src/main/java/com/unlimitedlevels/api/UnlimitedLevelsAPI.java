package com.unlimitedlevels.api;

import com.unlimitedlevels.UnlimitedLevelsPlugin;
import com.unlimitedlevels.data.PlayerData;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * 给其它插件调用的静态门面（不想依赖 PlaceholderAPI 时可以用这个）。
 *
 * <pre>
 * int level = UnlimitedLevelsAPI.getLevel(player);
 * UnlimitedLevelsAPI.addExp(player, 500);
 * </pre>
 *
 * <p>所有方法在本插件未安装 / 未启用时都会安全返回 0 或空操作。</p>
 */
public final class UnlimitedLevelsAPI {

    private UnlimitedLevelsAPI() {
    }

    public static UnlimitedLevelsPlugin getPlugin() {
        Plugin plugin = Bukkit.getPluginManager().getPlugin("UnlimitedLevels");
        if (plugin instanceof UnlimitedLevelsPlugin && plugin.isEnabled()) {
            return (UnlimitedLevelsPlugin) plugin;
        }
        return null;
    }

    public static boolean isAvailable() {
        return getPlugin() != null;
    }

    /** 玩家当前等级；拿不到数据时返回 0。 */
    public static int getLevel(Player player) {
        PlayerData data = data(player);
        return data == null ? 0 : data.getLevel();
    }

    /** 玩家当前等级内的经验。 */
    public static long getExp(Player player) {
        PlayerData data = data(player);
        return data == null ? 0L : data.getExp();
    }

    /** 玩家升到下一级还需要的总经验；满级返回 0。 */
    public static long getRequiredExp(Player player) {
        UnlimitedLevelsPlugin plugin = getPlugin();
        PlayerData data = data(player);
        if (plugin == null || data == null) {
            return 0L;
        }
        return plugin.getLevelManager().requiredExp(data.getLevel());
    }

    /** 当前等级的经验进度百分比（0-100）。 */
    public static int getPercent(Player player) {
        UnlimitedLevelsPlugin plugin = getPlugin();
        PlayerData data = data(player);
        if (plugin == null || data == null) {
            return 0;
        }
        return plugin.getLevelManager().percent(data);
    }

    /** 增加经验（会自动连续升级，并触发本插件的两个事件）。 */
    public static void addExp(Player player, long amount) {
        UnlimitedLevelsPlugin plugin = getPlugin();
        if (plugin != null && player != null) {
            plugin.getLevelManager().addExp(player, amount);
        }
    }

    /** 直接设置等级（经验清零）。 */
    public static void setLevel(Player player, int level) {
        UnlimitedLevelsPlugin plugin = getPlugin();
        if (plugin != null && player != null) {
            plugin.getLevelManager().setLevel(player, level);
        }
    }

    private static PlayerData data(Player player) {
        UnlimitedLevelsPlugin plugin = getPlugin();
        if (plugin == null || player == null) {
            return null;
        }
        return plugin.getDataStore().get(player);
    }
}
