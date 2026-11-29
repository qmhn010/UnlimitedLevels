package com.unlimitedlevels.hook;

import com.unlimitedlevels.UnlimitedLevelsPlugin;
import com.unlimitedlevels.config.Settings;
import com.unlimitedlevels.data.DataStore;
import com.unlimitedlevels.data.PlayerData;
import com.unlimitedlevels.display.DisplayManager;
import com.unlimitedlevels.level.LevelManager;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.Locale;

/**
 * PlaceholderAPI 扩展：把自定义等级暴露成 {@code %ul_xxx%} / {@code %unlimitedlevels_xxx%}，
 * 供聊天、计分板、全息、Tab 列表等其它插件使用。
 *
 * <p>只在服务端装了 PlaceholderAPI 时才会被加载；没装时这个类永远不会被触碰，
 * 因此不需要在 plugin.yml 里加 depend。</p>
 */
public final class PlaceholderHook extends PlaceholderExpansion {

    private final UnlimitedLevelsPlugin plugin;
    private final Settings settings;
    private final DataStore store;
    private final LevelManager levelManager;
    private final DisplayManager displayManager;
    private final String identifier;

    public PlaceholderHook(UnlimitedLevelsPlugin plugin, String identifier) {
        this.plugin = plugin;
        this.settings = plugin.getSettings();
        this.store = plugin.getDataStore();
        this.levelManager = plugin.getLevelManager();
        this.displayManager = plugin.getDisplayManager();
        this.identifier = identifier;
    }

    @Override
    public String getIdentifier() {
        return identifier;
    }

    @Override
    public String getAuthor() {
        return "UnlimitedLevels";
    }

    @Override
    public String getVersion() {
        return plugin.getDescription().getVersion();
    }

    /** 返回 true：执行 /papi reload 时不会把本扩展卸载掉。 */
    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        if (params == null || params.isEmpty()) {
            return null;
        }
        PlayerData data = resolve(player);
        if (data == null) {
            // 没有数据时返回空串，避免聊天里暴露出 %ul_level% 原文
            return "";
        }
        String key = params.toLowerCase(Locale.ROOT);
        long required = levelManager.requiredExp(data.getLevel());
        int percent = levelManager.percent(data);

        if (key.equals("level") || key.equals("lvl")) {
            return String.valueOf(data.getLevel());
        }
        if (key.equals("exp")) {
            return displayManager.formatNumber(data.getExp());
        }
        if (key.equals("exp_raw")) {
            return String.valueOf(data.getExp());
        }
        if (key.equals("required") || key.equals("need")) {
            return required <= 0L ? "MAX" : displayManager.formatNumber(required);
        }
        if (key.equals("remaining") || key.equals("left")) {
            if (required <= 0L) {
                return "0";
            }
            long left = required - data.getExp();
            return displayManager.formatNumber(left < 0L ? 0L : left);
        }
        if (key.equals("percent") || key.equals("progress")) {
            return String.valueOf(percent);
        }
        if (key.equals("bar")) {
            return displayManager.buildBar(percent);
        }
        if (key.equals("max_level")) {
            return settings.maxLevel > 0 ? displayManager.formatNumber(settings.maxLevel) : "MAX";
        }
        if (key.equals("player") || key.equals("name")) {
            return data.getName();
        }
        return null;
    }

    /** 在线玩家取实时数据，离线玩家读缓存。 */
    private PlayerData resolve(OfflinePlayer offlinePlayer) {
        if (offlinePlayer == null) {
            return null;
        }
        Player online = offlinePlayer.getPlayer();
        if (online != null && online.isOnline()) {
            return store.get(online);
        }
        return store.getIfPresent(offlinePlayer.getUniqueId());
    }
}
