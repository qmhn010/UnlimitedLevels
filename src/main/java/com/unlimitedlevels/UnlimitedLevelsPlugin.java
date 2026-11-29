package com.unlimitedlevels;

import com.unlimitedlevels.command.UnlimitedLevelsCommand;
import com.unlimitedlevels.config.Settings;
import com.unlimitedlevels.data.DataStore;
import com.unlimitedlevels.display.DisplayManager;
import com.unlimitedlevels.hook.PlaceholderHook;
import com.unlimitedlevels.level.LevelManager;
import com.unlimitedlevels.listener.PlayerListener;
import com.unlimitedlevels.util.ActionBar;
import com.unlimitedlevels.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.logging.Level;

/**
 * UnlimitedLevels 主类。
 *
 * <p>功能概述：</p>
 * <ul>
 *   <li>用一套完全自定义的等级/经验体系取代原版经验（等级上限可配置为无限）</li>
 *   <li>把客户端上的原版经验条强制压成空槽，屏蔽原版等级数字</li>
 *   <li>通过 ActionBar 或侧边栏显示真实等级（1.8.8 ~ 1.12.2 全兼容）</li>
 * </ul>
 */
public final class UnlimitedLevelsPlugin extends JavaPlugin {

    private Settings settings;
    private Messages messages;
    private DataStore dataStore;
    private LevelManager levelManager;
    private DisplayManager displayManager;
    private ActionBar actionBar;
    private FileConfiguration config;
    private BukkitTask autosaveTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        config = loadConfigUtf8();
        settings = new Settings();
        settings.reload(config);
        messages = new Messages(settings);

        actionBar = new ActionBar(this);
        dataStore = new DataStore(this);
        dataStore.load();

        levelManager = new LevelManager(this, settings, dataStore, messages);
        displayManager = new DisplayManager(this, settings, dataStore, levelManager, actionBar, messages);

        getServer().getPluginManager().registerEvents(
                new PlayerListener(this, settings, dataStore, levelManager, displayManager, messages), this);

        UnlimitedLevelsCommand executor =
                new UnlimitedLevelsCommand(this, settings, dataStore, levelManager, messages);
        PluginCommand command = getCommand("unlimitedlevels");
        if (command != null) {
            command.setExecutor(executor);
            command.setTabCompleter(executor);
        } else {
            getLogger().warning("无法注册命令 unlimitedlevels，请检查 plugin.yml 是否完整。");
        }

        displayManager.start();
        scheduleAutosave();
        registerPlaceholders();

        //  /reload 或插件热加载时，已经在线的玩家也要立即生效
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (dataStore.get(player).isHideVanillaBar(settings)) {
                displayManager.applyVanillaState(player);
                if (settings.resourcePack != null && !settings.resourcePack.trim().isEmpty()) {
                    try {
                        player.setResourcePack(settings.resourcePack.trim());
                    } catch (Throwable ignored) {
                        // 忽略
                    }
                }
            }
            displayManager.update(player);
        }

        getLogger().info("UnlimitedLevels 已启用 | 等级上限: "
                + (settings.maxLevel > 0 ? String.valueOf(settings.maxLevel) : "无限制")
                + " | 经验条: " + settings.barMode
                + " | 经验来源: " + settings.xpFlow
                + " | 附加显示: " + settings.displayMode);
    }

    @Override
    public void onDisable() {
        if (autosaveTask != null) {
            autosaveTask.cancel();
            autosaveTask = null;
        }
        if (displayManager != null) {
            displayManager.stop();
        }
        if (dataStore != null) {
            dataStore.saveAllSync();
        }
    }

    /** /ul reload：原地刷新配置，不重建监听器。 */
    public void reloadAll() {
        config = loadConfigUtf8();
        settings.reload(config);
        scheduleAutosave();
        displayManager.restart();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (dataStore.get(player).isHideVanillaBar(settings)) {
                displayManager.applyVanillaState(player);
            }
            displayManager.update(player);
        }
    }

    /**
     * 始终用 UTF-8 读取 config.yml。
     *
     * <p>Spigot 1.8.x ~ 1.12.x 在读取插件 jar 内的 config.yml 时会退回到
     * {@code Charset.defaultCharset()}（中文 Windows 上是 GBK），会导致中文配置乱码并打印
     * "Default system encoding may have misread config.yml" 警告。这里显式指定 UTF-8，
     * 配合 plugin.yml 中的 {@code awareness: [!@UTF8]} 彻底避免该问题。</p>
     */
    private FileConfiguration loadConfigUtf8() {
        File file = new File(getDataFolder(), "config.yml");
        YamlConfiguration yaml = new YamlConfiguration();
        if (!file.exists()) {
            getLogger().warning("找不到 config.yml，将使用内置默认值。");
            return yaml;
        }
        try {
            InputStream stream = new FileInputStream(file);
            try {
                yaml.load(new InputStreamReader(stream, Charset.forName("UTF-8")));
            } finally {
                stream.close();
            }
        } catch (Exception ex) {
            getLogger().log(Level.SEVERE, "读取 config.yml 失败，将使用内置默认值", ex);
        }
        return yaml;
    }

    /**
     * 注册 PlaceholderAPI 扩展（可选）。
     *
     * <p>没装 PlaceholderAPI、或它没能正常启用时直接跳过 ——
     * {@link PlaceholderHook} 这个类此时根本不会被加载，所以不会出现 NoClassDefFoundError。</p>
     */
    private void registerPlaceholders() {
        Plugin placeholderApi = getServer().getPluginManager().getPlugin("PlaceholderAPI");
        if (placeholderApi == null || !placeholderApi.isEnabled()) {
            return;
        }
        try {
            int registered = 0;
            for (String identifier : new String[]{"ul", "unlimitedlevels"}) {
                if (new PlaceholderHook(this, identifier).register()) {
                    registered++;
                }
            }
            if (registered > 0) {
                getLogger().info("已注册 PlaceholderAPI 占位符: %ul_level% / %unlimitedlevels_level% 等。");
            } else {
                getLogger().warning("PlaceholderAPI 占位符注册失败：标识符可能已被其它扩展占用。");
            }
        } catch (Throwable throwable) {
            getLogger().warning("PlaceholderAPI 占位符注册失败（不影响插件其它功能）: " + throwable);
        }
    }

    private void scheduleAutosave() {
        if (autosaveTask != null) {
            autosaveTask.cancel();
            autosaveTask = null;
        }
        if (settings.autosaveMinutes <= 0) {
            return;
        }
        long ticks = settings.autosaveMinutes * 60L * 20L;
        autosaveTask = Bukkit.getScheduler().runTaskTimer(this, new Runnable() {
            @Override
            public void run() {
                dataStore.saveAllAsync();
            }
        }, ticks, ticks);
    }

    public Settings getSettings() {
        return settings;
    }

    public Messages getMessages() {
        return messages;
    }

    public DataStore getDataStore() {
        return dataStore;
    }

    public LevelManager getLevelManager() {
        return levelManager;
    }

    public DisplayManager getDisplayManager() {
        return displayManager;
    }

    public ActionBar getActionBar() {
        return actionBar;
    }
}
