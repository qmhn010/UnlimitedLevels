package com.unlimitedlevels.listener;

import com.unlimitedlevels.UnlimitedLevelsPlugin;
import com.unlimitedlevels.config.Settings;
import com.unlimitedlevels.data.DataStore;
import com.unlimitedlevels.data.PlayerData;
import com.unlimitedlevels.display.DisplayManager;
import com.unlimitedlevels.level.LevelManager;
import com.unlimitedlevels.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerExpChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLevelChangeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 原版经验拦截 + 玩家生命周期处理。
 */
public final class PlayerListener implements Listener {

    /** 匹配 /xp、/experience 及其带参数形式 */
    private static final Pattern VANILLA_XP_COMMAND = Pattern.compile("^/(xp|experience)(\\s.*)?$", Pattern.CASE_INSENSITIVE);

    private final UnlimitedLevelsPlugin plugin;
    private final Settings settings;
    private final DataStore store;
    private final LevelManager levelManager;
    private final DisplayManager displayManager;
    private final Messages messages;

    /** 外部改动告警的节流表（每玩家 5 秒最多一条）。 */
    private final Map<UUID, Long> lastExternalWarn = new HashMap<UUID, Long>();

    public PlayerListener(UnlimitedLevelsPlugin plugin, Settings settings, DataStore store,
                          LevelManager levelManager, DisplayManager displayManager, Messages messages) {
        this.plugin = plugin;
        this.settings = settings;
        this.store = store;
        this.levelManager = levelManager;
        this.displayManager = displayManager;
        this.messages = messages;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        final Player player = event.getPlayer();
        final PlayerData data = store.get(player);
        if (data.isHideVanillaBar(settings)) {
            displayManager.applyVanillaState(player);
            sendResourcePack(player);
        }
        Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
            @Override
            public void run() {
                if (player.isOnline()) {
                    displayManager.update(player);
                }
            }
        }, 10L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        displayManager.remove(event.getPlayer());
        store.saveAllAsync();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        final Player player = event.getPlayer();
        if (!store.get(player).isHideVanillaBar(settings)) {
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
            @Override
            public void run() {
                if (player.isOnline()) {
                    displayManager.applyVanillaState(player);
                }
            }
        }, 5L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        final Player player = event.getPlayer();
        if (!store.get(player).isHideVanillaBar(settings)) {
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
            @Override
            public void run() {
                if (player.isOnline()) {
                    displayManager.applyVanillaState(player);
                }
            }
        }, 5L);
    }

    /**
     * 经验球 / 经验瓶带来的原版经验。
     *
     * <p>用 MONITOR 优先级读取，保证 AttributePlus / ItemLoreStats 之类插件的经验加成
     * （不管它们在哪个优先级改写 amount）都已经计算完毕。
     * {@code xp-flow: PASSTHROUGH} 时不改动 amount，让原版经验先生效，
     * 再在下一 tick 把经验条同步回插件自己的数值。</p>
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExpChange(PlayerExpChangeEvent event) {
        final Player player = event.getPlayer();
        final PlayerData data = store.get(player);
        if (!data.isHideVanillaBar(settings)) {
            return;
        }
        int amount = event.getAmount();
        // 已满级：再怎么加也不会升级，直接拦掉，避免 PASSTHROUGH 下原版反复判定升级
        boolean maxed = levelManager.isMaxLevel(data.getLevel());
        if (settings.xpFlow == Settings.XpFlow.INTERCEPT || maxed) {
            event.setAmount(0);
        }
        if (amount > 0 && !maxed) {
            long custom = Math.round(amount * settings.xpGainMultiplier);
            if (custom > 0L) {
                levelManager.addExp(player, custom);
            }
        }
        // 原版可能在事件之后才把经验写进玩家数据，下一 tick 再同步/压回
        Bukkit.getScheduler().runTask(plugin, new Runnable() {
            @Override
            public void run() {
                if (player.isOnline()) {
                    displayManager.applyVanillaState(player);
                }
            }
        });
    }

    /**
     * MIRROR 模式下原版会按「等级 × 7」掉落经验球，高等级时死亡瞬间会刷出上百个球，
     * 这里把死亡掉落清掉（自定义经验保存在插件里，不受影响）。
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        if (!settings.zeroDeathDrop || settings.barMode != Settings.BarMode.MIRROR) {
            return;
        }
        Player player = event.getEntity();
        if (player == null || !store.get(player).isHideVanillaBar(settings)) {
            return;
        }
        if (event.getDroppedExp() != 0) {
            event.setDroppedExp(0);
        }
    }

    /**
     * MIRROR 模式下原版附魔台会扣等级，但下一 tick 就会被同步回来（等于免费附魔）。
     * 打开 {@code vanilla.enchant-cost} 后改为扣除自定义等级。
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEnchant(EnchantItemEvent event) {
        if (!settings.enchantCost || settings.barMode != Settings.BarMode.MIRROR) {
            return;
        }
        Player player = event.getEnchanter();
        if (player == null || !store.get(player).isHideVanillaBar(settings)) {
            return;
        }
        int cost = event.getExpLevelCost();
        if (cost > 0) {
            levelManager.takeLevels(player, cost);
        }
    }

    /**
     * 任何来源（附魔、铁砧、其它插件、原版指令）改动了原版等级时：
     * HIDDEN 模式压回 0，MIRROR 模式重新同步成自定义等级。
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onLevelChange(PlayerLevelChangeEvent event) {
        final Player player = event.getPlayer();
        final PlayerData data = store.get(player);
        if (!data.isHideVanillaBar(settings)) {
            return;
        }
        if (settings.barMode == Settings.BarMode.MIRROR) {
            // 值和我们自己写入的一致，说明这次事件是我们自己触发的，不用再处理
            if (event.getNewLevel() == data.getLevel()) {
                return;
            }
            // 别的插件把等级改成了第三个值 —— 记一条日志，方便定位是谁在抢经验条
            warnExternalLevelChange(player, data, event.getNewLevel());
        } else if (event.getNewLevel() == 0) {
            return;
        }
        Bukkit.getScheduler().runTask(plugin, new Runnable() {
            @Override
            public void run() {
                if (player.isOnline()) {
                    displayManager.applyVanillaState(player);
                }
            }
        });
    }

    /**
     * 原版等级被外部改成「既不是 0 也不是插件存储值」时记录一次（每个玩家 5 秒最多一条）。
     * 出现这条日志基本可以确定是另一个插件在管理等级/经验条。
     */
    private void warnExternalLevelChange(Player player, PlayerData data, int newLevel) {
        long now = System.currentTimeMillis();
        Long last = lastExternalWarn.get(player.getUniqueId());
        if (last != null && now - last.longValue() < 5000L) {
            return;
        }
        lastExternalWarn.put(player.getUniqueId(), Long.valueOf(now));
        plugin.getLogger().warning("检测到外部改动: " + player.getName() + " 的原版等级被改成 " + newLevel
                + "（本插件存储的是 " + data.getLevel() + "），已同步回去。"
                + " 如果服务器上还有其它插件在管理等级/经验条，请关掉它的相关功能。");
    }

    /**
     * 拦截原版 /xp、/experience 指令，避免玩家用指令绕开自定义经验体系。
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (!settings.blockVanillaXpCommand) {
            return;
        }
        Player player = event.getPlayer();
        if (player.hasPermission("unlimitedlevels.bypass")) {
            return;
        }
        if (!store.get(player).isHideVanillaBar(settings)) {
            return;
        }
        String message = event.getMessage();
        if (message == null || !VANILLA_XP_COMMAND.matcher(message.toLowerCase(Locale.ROOT)).matches()) {
            return;
        }
        event.setCancelled(true);
        event.getPlayer().sendMessage(messages.prefixed("xp-command-blocked",
                "&c原版经验已被本插件接管，请使用 &f/ul info &c查看等级。"));
    }

    private void sendResourcePack(Player player) {
        String url = settings.resourcePack;
        if (url == null || url.trim().isEmpty()) {
            return;
        }
        try {
            player.setResourcePack(url.trim());
        } catch (Throwable throwable) {
            plugin.getLogger().warning("下发资源包失败: " + throwable);
        }
    }
}
