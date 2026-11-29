package com.unlimitedlevels.display;

import com.unlimitedlevels.UnlimitedLevelsPlugin;
import com.unlimitedlevels.config.Settings;
import com.unlimitedlevels.data.DataStore;
import com.unlimitedlevels.data.PlayerData;
import com.unlimitedlevels.level.LevelManager;
import com.unlimitedlevels.util.ActionBar;
import com.unlimitedlevels.util.ExpDisplay;
import com.unlimitedlevels.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 等级显示 + 原版经验条屏蔽。
 *
 * <p>屏蔽原理：把玩家客户端上的原版等级/经验强制压成 0，并取消经验球带来的原版经验。
 * 原版经验条绘制时 level 为 0 不会画等级数字、经验为 0 不会画绿色进度，
 * 因此玩家看到的就是一条空槽；真正的等级由 ActionBar / 侧边栏展示。</p>
 */
public final class DisplayManager {

    private final UnlimitedLevelsPlugin plugin;
    private final Settings settings;
    private final DataStore store;
    private final LevelManager levelManager;
    private final ActionBar actionBar;
    private final Messages messages;
    private final ExpDisplay expDisplay;

    /** 经验条最多画到 99.99%，不能是 1.0（否则会触发原版的升级判定）。 */
    public static final float MAX_BAR_PROGRESS = 0.9999F;

    private final Map<UUID, ScoreboardDisplay> boards = new HashMap<UUID, ScoreboardDisplay>();
    private BukkitTask displayTask;
    private BukkitTask enforceTask;

    public DisplayManager(UnlimitedLevelsPlugin plugin, Settings settings, DataStore store,
                          LevelManager levelManager, ActionBar actionBar, Messages messages) {
        this.plugin = plugin;
        this.settings = settings;
        this.store = store;
        this.levelManager = levelManager;
        this.actionBar = actionBar;
        this.messages = messages;
        this.expDisplay = new ExpDisplay(plugin);
    }

    public void start() {
        stop();
        if (settings.displayMode != Settings.DisplayMode.NONE) {
            displayTask = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
                @Override
                public void run() {
                    updateAll();
                }
            }, 20L, settings.displayIntervalTicks);
        }
        enforceTask = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            @Override
            public void run() {
                enforceVanillaState();
            }
        }, 20L, settings.enforceIntervalTicks);
    }

    public void restart() {
        start();
    }

    public void stop() {
        if (displayTask != null) {
            displayTask.cancel();
            displayTask = null;
        }
        if (enforceTask != null) {
            enforceTask.cancel();
            enforceTask = null;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            remove(player);
        }
        boards.clear();
    }

    public void updateAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            update(player);
        }
    }

    /** 刷新单个玩家的等级显示。 */
    public void update(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        PlayerData data = store.get(player);

        // MIRROR 模式：自定义等级就是原版经验条上的等级
        if (settings.barMode == Settings.BarMode.MIRROR && data.isHideVanillaBar(settings)) {
            syncVanillaBar(player, data);
        }

        if (settings.displayMode == Settings.DisplayMode.NONE) {
            return;
        }

        if (settings.displayMode == Settings.DisplayMode.ACTIONBAR
                || settings.displayMode == Settings.DisplayMode.BOTH) {
            List<String> lines = formatLines(settings.actionBarLines, player, data);
            actionBar.send(player, join(lines));
        }

        if (settings.displayMode == Settings.DisplayMode.SCOREBOARD
                || settings.displayMode == Settings.DisplayMode.BOTH) {
            ScoreboardDisplay display = boards.get(player.getUniqueId());
            if (display == null) {
                // 每个玩家一个独立计分板，名称固定即可（1.8 的 objective 名有 16 字符限制）
                display = new ScoreboardDisplay("ul_board", Math.max(1, settings.scoreboardLines.size()));
                boards.put(player.getUniqueId(), display);
            }
            if (player.getScoreboard() != display.getScoreboard()) {
                player.setScoreboard(display.getScoreboard());
            }
            display.update(messages.color(settings.scoreboardTitle),
                    formatLines(settings.scoreboardLines, player, data));
        }
    }

    /** 玩家退出 / 关服时清理计分板，恢复主计分板。 */
    public void remove(Player player) {
        ScoreboardDisplay display = boards.remove(player.getUniqueId());
        if (display != null) {
            if (player.isOnline() && player.getScoreboard() == display.getScoreboard()) {
                player.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
            }
            display.unregister();
        }
    }

    /** 按当前 bar-mode 把「原版经验条状态」应用到玩家身上。 */
    public void applyVanillaState(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        PlayerData data = store.get(player);
        if (!data.isHideVanillaBar(settings)) {
            return;
        }
        if (settings.barMode == Settings.BarMode.MIRROR) {
            syncVanillaBar(player, data);
        } else {
            applyVanillaZero(player);
        }
    }

    /**
     * 把自定义等级 / 进度镜像到原版等级与经验条上。
     *
     * <p>1.8 ~ 1.12 的协议用 VarInt 传输等级、客户端也只是把数字画出来，
     * 因此几万、几十万级都能正常显示；真正需要处理的是服务端 {@code experienceTotal}
     * 是 int（会溢出）以及原版升级公式，所以这里把 total 钉死在 0，等级/进度全部由插件写入。</p>
     */
    public void syncVanillaBar(Player player, PlayerData data) {
        if (player == null) {
            return;
        }
        int level = data.getLevel();
        float progress = barProgress(data);
        if (player.getLevel() != level) {
            player.setLevel(level);
        }
        if (Math.abs(player.getExp() - progress) > 0.0005F) {
            player.setExp(progress);
        }
        if (player.getTotalExperience() != 0) {
            player.setTotalExperience(0);
        }
        if (settings.hideVanillaDisplay) {
            // 服务端等级保持真实（其它插件读 getLevel() 正常），只把客户端看到的值改成 0
            expDisplay.hide(player);
        }
    }

    /**
     * 经验条填充比例（0 ~ 1），纯计算，便于单独测试。
     *
     * <p><b>绝对不能返回 1.0</b>：原版 {@code EntityHuman#addExperience} 的升级判断是
     * {@code for (; this.exp >= 1.0F; ...)}，只要客户端/服务端的 exp 正好等于 1.0，
     * 下一次捡经验球（哪怕这次只加 0 点）都会触发一次原版升级 +1，
     * 然后被本插件同步回来 —— 表现为等级数字在 N 和 N+1 之间反复横跳。
     * 所以这里封顶在 0.9999，视觉上和满条没有区别（183px 里差 0.02px）。</p>
     */
    public float barProgress(PlayerData data) {
        long required = levelManager.requiredExp(data.getLevel());
        if (required <= 0L) {
            // 已满级：画到视觉上的满条，但不能等于 1.0
            return MAX_BAR_PROGRESS;
        }
        double ratio = data.getExp() / (double) required;
        if (ratio <= 0.0D) {
            return 0.0F;
        }
        return (float) Math.min((double) MAX_BAR_PROGRESS, ratio);
    }

    /** 把原版等级 / 经验条强制清零。 */
    public void applyVanillaZero(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        if (player.getLevel() != 0) {
            player.setLevel(0);
        }
        if (player.getExp() != 0.0F) {
            player.setExp(0.0F);
        }
        if (player.getTotalExperience() != 0) {
            player.setTotalExperience(0);
        }
    }

    private void enforceVanillaState() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            PlayerData data = store.get(player);
            if (!data.isHideVanillaBar(settings)) {
                continue;
            }
            if (settings.barMode == Settings.BarMode.MIRROR) {
                syncVanillaBar(player, data);
            } else if (player.getLevel() != 0 || player.getExp() != 0.0F || player.getTotalExperience() != 0) {
                applyVanillaZero(player);
            }
        }
    }

    // ------------------------------------------------------------------
    // 文本处理
    // ------------------------------------------------------------------

    private List<String> formatLines(List<String> templates, Player player, PlayerData data) {
        List<String> result = new ArrayList<String>(templates.size());
        for (String template : templates) {
            result.add(messages.color(applyPlaceholders(template, player, data)));
        }
        return result;
    }

    private String applyPlaceholders(String template, Player player, PlayerData data) {
        if (template == null) {
            return "";
        }
        long required = levelManager.requiredExp(data.getLevel());
        int percent = levelManager.percent(data);
        return Messages.replace(template,
                "%player%", player.getName(),
                "%level%", String.valueOf(data.getLevel()),
                "%exp%", formatNumber(data.getExp()),
                "%required%", required <= 0L ? "MAX" : formatNumber(required),
                "%percent%", String.valueOf(percent),
                "%bar%", buildBar(percent),
                "%max-level%", settings.maxLevel > 0 ? formatNumber(settings.maxLevel) : "MAX");
    }

    /** 生成进度条文本（已翻译颜色），PlaceholderAPI 的 %ul_bar% 也用它。 */
    public String buildBar(int percent) {
        int filled = (int) Math.round(settings.barLength * (percent / 100.0D));
        if (filled < 0) {
            filled = 0;
        }
        if (filled > settings.barLength) {
            filled = settings.barLength;
        }
        StringBuilder builder = new StringBuilder();
        builder.append(messages.color(settings.barFilledColor));
        for (int i = 0; i < settings.barLength; i++) {
            if (i == filled) {
                builder.append(messages.color(settings.barEmptyColor));
            }
            builder.append(settings.barSymbol);
        }
        return builder.toString();
    }

    /** 数字格式化（是否加千位分隔符由 display.group-digits 控制）。 */
    public String formatNumber(long value) {
        if (!settings.groupDigits) {
            return String.valueOf(value);
        }
        return String.format(Locale.US, "%,d", value);
    }

    private static String join(List<String> lines) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) {
                builder.append('\n');
            }
            builder.append(lines.get(i));
        }
        return builder.toString();
    }
}
