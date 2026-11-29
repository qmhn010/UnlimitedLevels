package com.unlimitedlevels.data;

import com.unlimitedlevels.UnlimitedLevelsPlugin;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * 玩家数据的加载 / 缓存 / 保存。数据文件: plugins/UnlimitedLevels/players.yml
 */
public final class DataStore {

    private final UnlimitedLevelsPlugin plugin;
    private final Map<UUID, PlayerData> cache = new ConcurrentHashMap<UUID, PlayerData>();
    private File file;

    public DataStore(UnlimitedLevelsPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        cache.clear();
        if (!plugin.getDataFolder().exists() && !plugin.getDataFolder().mkdirs()) {
            plugin.getLogger().warning("无法创建插件数据目录: " + plugin.getDataFolder().getAbsolutePath());
        }
        file = new File(plugin.getDataFolder(), "players.yml");
        if (!file.exists()) {
            try {
                if (!file.createNewFile()) {
                    plugin.getLogger().warning("无法创建数据文件: " + file.getAbsolutePath());
                }
            } catch (IOException ex) {
                plugin.getLogger().warning("创建数据文件失败: " + ex.getMessage());
            }
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        boolean parsed;
        try {
            InputStream stream = new FileInputStream(file);
            try {
                // 显式 UTF-8，避免系统默认编码不是 UTF-8 时读花
                yaml.load(new InputStreamReader(stream, Charset.forName("UTF-8")));
            } finally {
                stream.close();
            }
            parsed = true;
        } catch (Exception ex) {
            parsed = false;
            plugin.getLogger().log(Level.SEVERE, "players.yml 解析失败（文件可能被上次崩溃写坏）", ex);
        }
        ConfigurationSection root = parsed ? yaml.getConfigurationSection("players") : null;
        int loaded = 0;
        if (root != null) {
            for (String key : root.getKeys(false)) {
                UUID uuid;
                try {
                    uuid = UUID.fromString(key);
                } catch (IllegalArgumentException ex) {
                    continue;
                }
                PlayerData data = new PlayerData(uuid, root.getString(key + ".name", ""));
                data.setLevel(root.getInt(key + ".level", 0));
                data.setExp(root.getLong(key + ".exp", 0));
                if (root.isSet(key + ".hide-vanilla-bar")) {
                    data.setHideVanillaBar(Boolean.valueOf(root.getBoolean(key + ".hide-vanilla-bar")));
                }
                cache.put(uuid, data);
                loaded++;
            }
        }
        // 文件里明明有内容却一个都没读出来 —— 先另存一份，绝不能让它被空数据覆盖掉
        if (loaded == 0 && file.length() > 2L) {
            File backup = new File(file.getParentFile(),
                    "players.yml.corrupt-" + System.currentTimeMillis());
            try {
                Files.copy(file.toPath(), backup.toPath());
                plugin.getLogger().severe("players.yml 里没有读出任何玩家数据，已备份到 "
                        + backup.getName() + " 以免被覆盖。请把它发给作者排查。");
            } catch (IOException ex) {
                plugin.getLogger().severe("备份 players.yml 失败: " + ex.getMessage());
            }
        }
        plugin.getLogger().info("已载入 " + loaded + " 名玩家的等级数据。");
    }

    /** 取（必要时创建）在线玩家的数据。 */
    public PlayerData get(Player player) {
        PlayerData data = cache.get(player.getUniqueId());
        if (data == null) {
            data = new PlayerData(player.getUniqueId(), player.getName());
            cache.put(player.getUniqueId(), data);
        } else if (!player.getName().equals(data.getName())) {
            data.setName(player.getName());
        }
        return data;
    }

    public PlayerData getIfPresent(UUID uuid) {
        return cache.get(uuid);
    }

    /** 当前内存中所有已知玩家数据（含离线）。 */
    public java.util.Collection<PlayerData> knownPlayers() {
        return cache.values();
    }

    public void put(PlayerData data) {
        cache.put(data.getUuid(), data);
    }

    /** 同步保存全部数据（关服 / /ul save 时调用）。 */
    public void saveAllSync() {
        writeSnapshot(snapshot());
    }

    /** 异步保存全部数据，避免卡主线程。 */
    public void saveAllAsync() {
        final List<PlayerData> snapshot = snapshot();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, new Runnable() {
            @Override
            public void run() {
                writeSnapshot(snapshot);
            }
        });
    }

    private List<PlayerData> snapshot() {
        List<PlayerData> list = new ArrayList<PlayerData>(cache.size());
        for (PlayerData data : cache.values()) {
            list.add(data.copy());
        }
        return list;
    }

    private void writeSnapshot(List<PlayerData> snapshot) {
        if (file == null) {
            file = new File(plugin.getDataFolder(), "players.yml");
        }
        YamlConfiguration yaml = new YamlConfiguration();
        for (PlayerData data : snapshot) {
            String base = "players." + data.getUuid() + ".";
            yaml.set(base + "name", data.getName());
            yaml.set(base + "level", Integer.valueOf(data.getLevel()));
            yaml.set(base + "exp", Long.valueOf(data.getExp()));
            if (data.getHideVanillaBarOverride() != null) {
                yaml.set(base + "hide-vanilla-bar", data.getHideVanillaBarOverride());
            }
        }
        // 先写临时文件再原子替换：进程被强杀时不会留下写了一半的 players.yml
        File temp = new File(file.getParentFile(), "players.yml.tmp");
        try {
            yaml.save(temp);
            try {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException moveError) {
                // 个别文件系统不支持替换式移动，退化成删除后重命名
                Files.deleteIfExists(file.toPath());
                Files.move(temp.toPath(), file.toPath());
            }
        } catch (IOException ex) {
            plugin.getLogger().warning("保存玩家数据失败: " + ex.getMessage());
        }
    }
}
