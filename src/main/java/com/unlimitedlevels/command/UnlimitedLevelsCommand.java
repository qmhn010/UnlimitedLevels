package com.unlimitedlevels.command;

import com.unlimitedlevels.UnlimitedLevelsPlugin;
import com.unlimitedlevels.config.Settings;
import com.unlimitedlevels.data.DataStore;
import com.unlimitedlevels.data.PlayerData;
import com.unlimitedlevels.level.LevelManager;
import com.unlimitedlevels.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * /ul 主命令实现。
 */
public final class UnlimitedLevelsCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUB_COMMANDS = Arrays.asList(
            "help", "info", "set", "add", "take", "setexp", "addexp", "reset", "bar", "save", "reload");

    private final UnlimitedLevelsPlugin plugin;
    private final Settings settings;
    private final DataStore store;
    private final LevelManager levelManager;
    private final Messages messages;

    public UnlimitedLevelsCommand(UnlimitedLevelsPlugin plugin, Settings settings, DataStore store,
                                  LevelManager levelManager, Messages messages) {
        this.plugin = plugin;
        this.settings = settings;
        this.store = store;
        this.levelManager = levelManager;
        this.messages = messages;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sendHelp(sender, label);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);

        if (sub.equals("reload")) {
            if (!requireAdmin(sender)) {
                return true;
            }
            plugin.reloadAll();
            sender.sendMessage(messages.prefixed("reloaded", "&a配置已重新加载。"));
            return true;
        }

        if (sub.equals("save")) {
            if (!requireAdmin(sender)) {
                return true;
            }
            store.saveAllSync();
            sender.sendMessage(messages.prefixed("saved", "&a玩家数据已保存。"));
            return true;
        }

        if (sub.equals("info")) {
            return handleInfo(sender, args);
        }

        // 以下为管理类命令
        if (!requireAdmin(sender)) {
            return true;
        }

        if (sub.equals("set") || sub.equals("add") || sub.equals("take")) {
            if (args.length < 3) {
                sender.sendMessage(messages.prefixed("usage", "&c用法: &f/ul <help|info|set|add|take|setexp|addexp|reset|bar|save|reload>"));
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(messages.prefixed("player-not-found",
                        "&c找不到玩家 &f%player% &c（离线玩家需先在本插件中存有数据）。", "%player%", args[1]));
                return true;
            }
            Integer amount = parseInt(sender, args[2]);
            if (amount == null) {
                return true;
            }
            if (sub.equals("set")) {
                int requested = amount.intValue();
                if (requested < 0) {
                    requested = 0;
                }
                if (requested > LevelManager.MAX_LEVEL) {
                    sender.sendMessage(messages.prefixed("level-too-high",
                            "&e等级最大只能到 &f%max%&e，已自动调整。",
                            "%max%", String.valueOf(LevelManager.MAX_LEVEL)));
                    requested = LevelManager.MAX_LEVEL;
                }
                levelManager.setLevel(target, requested);
                PlayerData setData = store.get(target);
                sender.sendMessage(messages.prefixed("level-set", "&a已将 &f%player% &a的等级设置为 &f%level%&a。",
                        "%player%", target.getName(),
                        "%level%", String.valueOf(setData.getLevel())));
                warnIfBarNotSynced(sender, target, setData);
            } else if (sub.equals("add")) {
                levelManager.addLevels(target, amount.intValue());
                sender.sendMessage(messages.prefixed("level-added", "&a已为 &f%player% &a增加 &f%amount% &a级，当前 &f%level% &a级。",
                        "%player%", target.getName(), "%amount%", String.valueOf(amount),
                        "%level%", String.valueOf(store.get(target).getLevel())));
            } else {
                levelManager.takeLevels(target, amount.intValue());
                sender.sendMessage(messages.prefixed("level-taken", "&a已为 &f%player% &a扣除 &f%amount% &a级，当前 &f%level% &a级。",
                        "%player%", target.getName(), "%amount%", String.valueOf(amount),
                        "%level%", String.valueOf(store.get(target).getLevel())));
            }
            return true;
        }

        if (sub.equals("setexp") || sub.equals("addexp")) {
            if (args.length < 3) {
                sender.sendMessage(messages.prefixed("usage", "&c用法: &f/ul <help|info|set|add|take|setexp|addexp|reset|bar|save|reload>"));
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(messages.prefixed("player-not-found",
                        "&c找不到玩家 &f%player% &c（离线玩家需先在本插件中存有数据）。", "%player%", args[1]));
                return true;
            }
            Long amount = parseLong(sender, args[2]);
            if (amount == null) {
                return true;
            }
            if (sub.equals("setexp")) {
                levelManager.setExp(target, amount.longValue());
                PlayerData data = store.get(target);
                sender.sendMessage(messages.prefixed("exp-set", "&a已将 &f%player% &a的经验设置为 &f%exp%&a。",
                        "%player%", target.getName(),
                        "%exp%", String.valueOf(data.getExp()),
                        "%required%", String.valueOf(levelManager.requiredExp(data.getLevel()))));
            } else {
                levelManager.addExp(target, amount.longValue());
                PlayerData data = store.get(target);
                sender.sendMessage(messages.prefixed("exp-added", "&a已为 &f%player% &a增加 &f%amount% &a经验，当前 &f%exp%&a/&f%required%&a。",
                        "%player%", target.getName(), "%amount%", String.valueOf(amount),
                        "%exp%", String.valueOf(data.getExp()),
                        "%required%", String.valueOf(levelManager.requiredExp(data.getLevel()))));
            }
            return true;
        }

        if (sub.equals("reset")) {
            if (args.length < 2) {
                sender.sendMessage(messages.prefixed("usage", "&c用法: &f/ul reset <玩家>"));
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(messages.prefixed("player-not-found",
                        "&c找不到玩家 &f%player% &c（离线玩家需先在本插件中存有数据）。", "%player%", args[1]));
                return true;
            }
            levelManager.reset(target);
            sender.sendMessage(messages.prefixed("level-reset", "&a已重置 &f%player% &a的等级与经验。",
                    "%player%", target.getName()));
            return true;
        }

        if (sub.equals("bar")) {
            if (args.length < 3) {
                sender.sendMessage(messages.prefixed("usage", "&c用法: &f/ul bar <玩家> <on|off>"));
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(messages.prefixed("player-not-found",
                        "&c找不到玩家 &f%player% &c（离线玩家需先在本插件中存有数据）。", "%player%", args[1]));
                return true;
            }
            String mode = args[2].toLowerCase(Locale.ROOT);
            boolean hide;
            if (mode.equals("on") || mode.equals("true") || mode.equals("hide")) {
                hide = true;
            } else if (mode.equals("off") || mode.equals("false") || mode.equals("show")) {
                hide = false;
            } else {
                sender.sendMessage(messages.prefixed("usage", "&c用法: &f/ul bar <玩家> <on|off>"));
                return true;
            }
            PlayerData data = store.get(target);
            data.setHideVanillaBar(Boolean.valueOf(hide));
            if (hide) {
                plugin.getDisplayManager().applyVanillaState(target);
                sender.sendMessage(messages.prefixed("bar-on", "&a已为 &f%player% &a开启原版经验条屏蔽。",
                        "%player%", target.getName()));
            } else {
                sender.sendMessage(messages.prefixed("bar-off", "&e已为 &f%player% &e关闭原版经验条屏蔽（该玩家的原版经验将恢复正常）。",
                        "%player%", target.getName()));
            }
            plugin.getDisplayManager().update(target);
            return true;
        }

        sendHelp(sender, label);
        return true;
    }

    // ------------------------------------------------------------------

    private boolean handleInfo(CommandSender sender, String[] args) {
        if (args.length >= 2) {
            if (!sender.hasPermission("unlimitedlevels.admin")) {
                sender.sendMessage(messages.prefixed("no-permission", "&c你没有权限执行该命令。"));
                return true;
            }
            Player online = Bukkit.getPlayerExact(args[1]);
            if (online != null) {
                sendInfo(sender, store.get(online), online.getName());
                return true;
            }
            PlayerData offline = findOfflineData(args[1]);
            if (offline == null) {
                sender.sendMessage(messages.prefixed("player-not-found",
                        "&c找不到玩家 &f%player% &c（离线玩家需先在本插件中存有数据）。", "%player%", args[1]));
                return true;
            }
            sendInfo(sender, offline, offline.getName().isEmpty() ? args[1] : offline.getName());
            return true;
        }

        if (!(sender instanceof Player)) {
            sender.sendMessage(messages.prefixed("usage", "&c用法: &f/ul info <玩家>"));
            return true;
        }
        if (!sender.hasPermission("unlimitedlevels.use") && !sender.hasPermission("unlimitedlevels.admin")) {
            sender.sendMessage(messages.prefixed("no-permission", "&c你没有权限执行该命令。"));
            return true;
        }
        Player player = (Player) sender;
        sendInfo(sender, store.get(player), player.getName());
        return true;
    }

    private void sendInfo(CommandSender sender, PlayerData data, String name) {
        long required = levelManager.requiredExp(data.getLevel());
        int percent = levelManager.percent(data);
        Player online = Bukkit.getPlayer(data.getUuid());
        String barLevel = online == null ? "-" : String.valueOf(online.getLevel());
        for (String line : settings.getInfoLines()) {
            sender.sendMessage(messages.color(Messages.replace(line,
                    "%player%", name,
                    "%level%", String.valueOf(data.getLevel()),
                    "%exp%", String.valueOf(data.getExp()),
                    "%required%", required <= 0L ? "MAX" : String.valueOf(required),
                    "%percent%", String.valueOf(percent),
                    "%bar-level%", barLevel,
                    "%max-level%", settings.maxLevel > 0 ? String.valueOf(settings.maxLevel) : "MAX")));
        }
    }

    private PlayerData findOfflineData(String name) {
        PlayerData cached = null;
        for (PlayerData data : plugin.getDataStore().knownPlayers()) {
            if (data.getName() != null && data.getName().equalsIgnoreCase(name)) {
                cached = data;
                break;
            }
        }
        if (cached != null) {
            return cached;
        }
        try {
            OfflinePlayer offline = Bukkit.getOfflinePlayer(name);
            if (offline != null && offline.hasPlayedBefore()) {
                return store.getIfPresent(offline.getUniqueId());
            }
        } catch (Throwable ignored) {
            // 忽略（某些服务端离线查询会失败）
        }
        return null;
    }

    private void sendHelp(CommandSender sender, String label) {
        sender.sendMessage(messages.color("&8&m--------&r &6UnlimitedLevels &8&m--------"));
        sender.sendMessage(messages.color("&f/" + label + " info [玩家] &7- 查看等级与经验"));
        sender.sendMessage(messages.color("&f/" + label + " set <玩家> <等级> &7- 设置等级"));
        sender.sendMessage(messages.color("&f/" + label + " add <玩家> <等级> &7- 增加等级"));
        sender.sendMessage(messages.color("&f/" + label + " take <玩家> <等级> &7- 扣除等级"));
        sender.sendMessage(messages.color("&f/" + label + " setexp <玩家> <经验> &7- 设置经验"));
        sender.sendMessage(messages.color("&f/" + label + " addexp <玩家> <经验> &7- 增加经验"));
        sender.sendMessage(messages.color("&f/" + label + " reset <玩家> &7- 重置等级"));
        sender.sendMessage(messages.color("&f/" + label + " bar <玩家> <on|off> &7- 开关本插件对该玩家经验条的接管"));
        sender.sendMessage(messages.color("&f/" + label + " save|reload &7- 保存数据 / 重载配置"));
    }

    /**
     * 自检：MIRROR 模式下如果「存储等级」和「原版经验条等级」对不上，直接告诉执行者原因，
     * 免得以为命令没生效。常见原因是该玩家被 /ul bar 关掉了接管，或有别的插件在改等级。
     */
    private void warnIfBarNotSynced(CommandSender sender, Player player, PlayerData data) {
        if (settings.barMode != Settings.BarMode.MIRROR) {
            return;
        }
        if (!data.isHideVanillaBar(settings)) {
            sender.sendMessage(messages.prefixed("bar-not-managed",
                    "&e提示: 该玩家的经验条未被本插件接管（可用 &f/ul bar %player% on &e恢复），所以原版经验条不会显示真实等级。",
                    "%player%", player.getName()));
            return;
        }
        int barLevel = player.getLevel();
        if (barLevel != data.getLevel()) {
            sender.sendMessage(messages.prefixed("bar-not-synced",
                    "&e提示: 存储等级为 &f%level% &e，但原版经验条显示 &f%bar% &e（可能被其它插件改写）。",
                    "%level%", String.valueOf(data.getLevel()),
                    "%bar%", String.valueOf(barLevel)));
        }
    }

    private boolean requireAdmin(CommandSender sender) {
        if (sender.hasPermission("unlimitedlevels.admin")) {
            return true;
        }
        sender.sendMessage(messages.prefixed("no-permission", "&c你没有权限执行该命令。"));
        return false;
    }

    private Integer parseInt(CommandSender sender, String raw) {
        try {
            return Integer.valueOf(Integer.parseInt(raw));
        } catch (NumberFormatException ex) {
            sender.sendMessage(messages.prefixed("invalid-number", "&c数字格式错误: &f%input%", "%input%", raw));
            return null;
        }
    }

    private Long parseLong(CommandSender sender, String raw) {
        try {
            return Long.valueOf(Long.parseLong(raw));
        } catch (NumberFormatException ex) {
            sender.sendMessage(messages.prefixed("invalid-number", "&c数字格式错误: &f%input%", "%input%", raw));
            return null;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> result = new ArrayList<String>();
            for (String sub : SUB_COMMANDS) {
                if (sub.startsWith(args[0].toLowerCase(Locale.ROOT))) {
                    result.add(sub);
                }
            }
            return result;
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("info") || sub.equals("set") || sub.equals("add") || sub.equals("take")
                    || sub.equals("setexp") || sub.equals("addexp") || sub.equals("reset") || sub.equals("bar")) {
                return filterPlayers(args[1]);
            }
            return Collections.emptyList();
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("bar")) {
            List<String> result = new ArrayList<String>();
            for (String option : Arrays.asList("on", "off")) {
                if (option.startsWith(args[2].toLowerCase(Locale.ROOT))) {
                    result.add(option);
                }
            }
            return result;
        }
        return Collections.emptyList();
    }

    private List<String> filterPlayers(String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        List<String> result = new ArrayList<String>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getName().toLowerCase(Locale.ROOT).startsWith(lower)) {
                result.add(player.getName());
            }
        }
        return result;
    }
}
