package com.unlimitedlevels.level;

import com.unlimitedlevels.UnlimitedLevelsPlugin;
import com.unlimitedlevels.api.UnlimitedLevelChangeEvent;
import com.unlimitedlevels.api.UnlimitedLevelUpEvent;
import com.unlimitedlevels.config.Settings;
import com.unlimitedlevels.data.DataStore;
import com.unlimitedlevels.data.PlayerData;
import com.unlimitedlevels.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

/**
 * 自定义等级 / 经验的核心逻辑。
 * 等级与经验完全独立于原版（原版等级被强制清零），因此没有 32767 之类的上限。
 */
public final class LevelManager {

    private static final Sound LEVEL_UP_SOUND = findSound("ENTITY_PLAYER_LEVELUP", "LEVEL_UP");
    private static final int MAX_LEVEL_UPS_PER_CALL = 1000000;
    /** 单次变化最多逐级发多少个升级事件，超过就只发最后一次（防止事件风暴卡主线程）。 */
    private static final int MAX_LEVEL_UP_EVENTS = 100;
    /**
     * 等级硬上限。等级用 int 存储，但取 {@code Integer.MAX_VALUE - 1} 是为了让所有
     * {@code level + 1} / {@code lo + 1} 之类的运算都不会溢出。
     */
    public static final int MAX_LEVEL = Integer.MAX_VALUE - 1;

    private final UnlimitedLevelsPlugin plugin;
    private final Settings settings;
    private final DataStore store;
    private final Messages messages;

    public LevelManager(UnlimitedLevelsPlugin plugin, Settings settings, DataStore store, Messages messages) {
        this.plugin = plugin;
        this.settings = settings;
        this.store = store;
        this.messages = messages;
    }

    public Settings getSettings() {
        return settings;
    }

    /**
     * 从 level 级升到 level + 1 级所需的经验；已满级时返回 0。
     *
     * <p>公式：{@code (base-exp + exp-increment × level) × exp-multiplier ^ level}</p>
     * <ul>
     *   <li>{@code exp-increment: 10} + {@code exp-multiplier: 1.0} → 100、110、120、130…（每级固定 +10）</li>
     *   <li>{@code exp-increment: 0} + {@code exp-multiplier: 1.0} → 100、100、100…（每级固定值）</li>
     *   <li>{@code exp-increment: 0} + {@code exp-multiplier: 1.08} → 100、108、117…（指数曲线）</li>
     *   <li>两者都配 → 先线性递增再乘以指数曲线</li>
     * </ul>
     */
    public long requiredExp(int level) {
        if (isMaxLevel(level)) {
            return 0L;
        }
        double value = (double) settings.baseExp + (double) settings.expIncrement * (double) level;
        if (settings.expMultiplier != 1.0D) {
            value *= Math.pow(settings.expMultiplier, level);
        }
        if (Double.isNaN(value) || value <= 0.0D) {
            return 1L;
        }
        long result = value >= 9.0E18D ? Long.MAX_VALUE : Math.round(value);
        if (result < 1L) {
            result = 1L;
        }
        if (settings.maxExpPerLevel > 0L && result > settings.maxExpPerLevel) {
            result = settings.maxExpPerLevel;
        }
        return result;
    }

    public boolean isMaxLevel(int level) {
        return settings.maxLevel > 0 && level >= settings.maxLevel;
    }

    /** 当前等级的经验百分比（0 - 100）。 */
    public int percent(PlayerData data) {
        if (isMaxLevel(data.getLevel())) {
            return 100;
        }
        long required = requiredExp(data.getLevel());
        if (required <= 0L) {
            return 100;
        }
        if (data.getExp() >= required) {
            return 100;
        }
        int percent = (int) Math.round(data.getExp() * 100.0D / required);
        if (percent < 0) {
            return 0;
        }
        return Math.min(percent, 100);
    }

    // ------------------------------------------------------------------
    // 修改入口
    // ------------------------------------------------------------------

    /** 增加经验（会自动连续升级）。 */
    public void addExp(Player player, long amount) {
        if (amount <= 0L) {
            return;
        }
        PlayerData data = store.get(player);
        int oldLevel = data.getLevel();
        long oldExp = data.getExp();
        Progression progression = advance(oldLevel, oldExp, amount);
        apply(player, oldLevel, oldExp, progression.level, progression.exp, "exp");
    }

    /**
     * 纯计算：把 level / exp 加上 amount 经验后折算成新的等级与剩余经验。
     * 不涉及任何 Bukkit 调用，方便单独测试。
     */
    public Progression advance(int level, long exp, long amount) {
        long newExp = exp + amount;
        if (newExp < 0L) {
            newExp = Long.MAX_VALUE;
        }
        if (settings.expMultiplier == 1.0D && settings.maxExpPerLevel <= 0L) {
            // 线性曲线（exp-multiplier = 1.0）能直接解出来：
            // 一次给几百万级经验也不会退化成几百万次循环，把主线程卡住
            Progression fast = advanceLinear(level, newExp);
            if (fast != null) {
                return fast;
            }
        }
        int newLevel = level;
        int guard = 0;
        while (!isMaxLevel(newLevel)) {
            if (newLevel >= MAX_LEVEL) {
                newLevel = MAX_LEVEL;
                break;
            }
            long required = requiredExp(newLevel);
            if (required <= 0L || newExp < required) {
                break;
            }
            newExp -= required;
            newLevel++;
            if (++guard > MAX_LEVEL_UPS_PER_CALL) {
                break;
            }
        }
        if (isMaxLevel(newLevel)) {
            newExp = 0L;
        }
        return new Progression(newLevel, newExp);
    }

    /**
     * 线性曲线（{@code exp-multiplier: 1.0}）下的 O(log n) 解法：
     * 用「升到 L 级所需累计经验」做二分，一次算出目标等级。
     *
     * <p>全程用 {@code long} 计算，并给两个循环都加了硬性迭代上限 ——
     * 之前用 {@code int} 时，等级接近 {@link #MAX_LEVEL} 会让 {@code lo + 1} 溢出成负数，
     * 导致二分永不收敛（服务器直接卡死，watchdog 强杀）。</p>
     */
    private Progression advanceLinear(int level, long expInLevel) {
        double total = cumulativeExp(level) + (double) expInLevel;
        if (Double.isNaN(total) || Double.isInfinite(total) || total < 0.0D) {
            return null;
        }
        long lo = Math.max(0L, (long) level);
        if (lo >= MAX_LEVEL) {
            return new Progression(MAX_LEVEL, 0L);
        }
        long hi = estimateUpperLevel(total);
        if (hi <= lo) {
            hi = lo + 1L;
        }
        if (hi > MAX_LEVEL) {
            hi = MAX_LEVEL;
        }
        // 保证 hi 一定超过答案；正常最多 ~31 次，64 次封顶纯属保险
        int guard = 0;
        while (hi < MAX_LEVEL && cumulativeExp(hi) <= total && guard++ < 64) {
            long next = hi * 2L + 1L;
            hi = next > MAX_LEVEL ? MAX_LEVEL : next;
        }
        // 二分：区间 [lo, hi] 单调，最多 ~31 次；128 次封顶保证绝对不会死循环
        guard = 0;
        while (lo + 1L < hi && guard++ < 128) {
            long mid = lo + (hi - lo) / 2L;
            if (cumulativeExp(mid) <= total) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        int target = (int) Math.min(lo, (long) MAX_LEVEL);
        if (settings.maxLevel > 0 && target > settings.maxLevel) {
            target = settings.maxLevel;
        }
        if (isMaxLevel(target)) {
            return new Progression(target, 0L);
        }
        double remaining = total - cumulativeExp(target);
        long remainingExp = remaining <= 0.0D ? 0L : Math.round(remaining);
        return new Progression(target, remainingExp);
    }

    /** 从 0 级升到 level 级累计需要的经验：base×L + inc×L×(L-1)/2。 */
    private double cumulativeExp(long level) {
        if (level <= 0L) {
            return 0.0D;
        }
        double sum = (double) settings.baseExp * (double) level;
        if (settings.expIncrement > 0L) {
            sum += (double) settings.expIncrement * (double) level * (double) (level - 1L) / 2.0D;
        }
        return sum;
    }

    /** 粗估答案的上界，只用于二分起点。 */
    private long estimateUpperLevel(double total) {
        double estimate;
        if (settings.expIncrement <= 0L) {
            estimate = total / (double) settings.baseExp + 2.0D;
        } else {
            estimate = Math.sqrt(2.0D * total / (double) settings.expIncrement) + 4.0D;
        }
        if (Double.isNaN(estimate) || estimate >= (double) MAX_LEVEL) {
            return MAX_LEVEL;
        }
        return (long) Math.ceil(estimate);
    }

    /** 等级推导结果。 */
    public static final class Progression {
        public final int level;
        public final long exp;

        public Progression(int level, long exp) {
            this.level = level;
            this.exp = exp;
        }
    }

    /** 直接设置等级（经验清零）。 */
    public void setLevel(Player player, int level) {
        PlayerData data = store.get(player);
        long requested = Math.max(0L, (long) level);
        if (settings.maxLevel > 0) {
            requested = Math.min(requested, (long) settings.maxLevel);
        }
        int target = (int) Math.min(requested, (long) MAX_LEVEL);
        apply(player, data.getLevel(), data.getExp(), target, 0L, "set");
    }

    /** 增加等级。 */
    public void addLevels(Player player, int levels) {
        if (levels <= 0) {
            return;
        }
        PlayerData data = store.get(player);
        long target = (long) data.getLevel() + (long) levels;
        setLevel(player, (int) Math.min(target, (long) MAX_LEVEL));
    }

    /** 扣除等级。 */
    public void takeLevels(Player player, int levels) {
        if (levels <= 0) {
            return;
        }
        PlayerData data = store.get(player);
        setLevel(player, Math.max(0, data.getLevel() - levels));
    }

    /** 直接设置当前等级的经验值。 */
    public void setExp(Player player, long exp) {
        PlayerData data = store.get(player);
        long target = Math.max(0L, exp);
        Progression progression = advance(data.getLevel(), 0L, target);
        apply(player, data.getLevel(), data.getExp(), progression.level, progression.exp, "setexp");
    }

    /** 重置等级与经验。 */
    public void reset(Player player) {
        PlayerData data = store.get(player);
        apply(player, data.getLevel(), data.getExp(), 0, 0L, "reset");
    }

    /**
     * 统一提交变化：先发事件（可取消），再落库、发升级事件/消息、刷新显示。
     */
    private void apply(Player player, int oldLevel, long oldExp, int newLevel, long newExp, String reason) {
        if (oldLevel == newLevel && oldExp == newExp) {
            return;
        }
        UnlimitedLevelChangeEvent event =
                new UnlimitedLevelChangeEvent(player, oldLevel, newLevel, oldExp, newExp, reason);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return;
        }

        PlayerData data = store.get(player);
        data.setLevel(newLevel);
        data.setExp(newExp);

        if (newLevel > oldLevel) {
            int gained = newLevel - oldLevel;
            if (gained <= MAX_LEVEL_UP_EVENTS) {
                for (int level = oldLevel + 1; level <= newLevel; level++) {
                    Bukkit.getPluginManager().callEvent(new UnlimitedLevelUpEvent(player, level - 1, level));
                }
            } else {
                // 一次跳几十万级（比如 /ul set 9999999）时逐级发事件会把主线程卡死，
                // 这里只发最后一个升级事件
                Bukkit.getPluginManager().callEvent(new UnlimitedLevelUpEvent(player, newLevel - 1, newLevel));
            }
            if (settings.levelUpSound && LEVEL_UP_SOUND != null) {
                try {
                    player.playSound(player.getLocation(), LEVEL_UP_SOUND, 1.0F, 1.0F);
                } catch (Throwable ignored) {
                    // 某些服务端可能移除了该音效
                }
            }
            // leveling.level-up-message: false，或把 messages.level-up 写成空串，都可以关掉这条提示
            if (settings.levelUpMessage) {
                String raw = settings.rawMessage("level-up", "");
                if (raw != null && !raw.trim().isEmpty()) {
                    messages.send(player, "level-up", raw, "%level%", String.valueOf(newLevel));
                }
            }
        }

        plugin.getDisplayManager().update(player);
    }

    private static Sound findSound(String... names) {
        for (String name : names) {
            try {
                return Sound.valueOf(name);
            } catch (Throwable ignored) {
                // 当前服务端没有这个音效名，试下一个
            }
        }
        return null;
    }
}
