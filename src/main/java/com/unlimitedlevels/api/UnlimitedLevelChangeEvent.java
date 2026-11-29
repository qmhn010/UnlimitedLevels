package com.unlimitedlevels.api;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * 玩家自定义等级 / 经验即将发生变化时触发（可取消）。
 * 取消后本次变化不会生效。
 */
public class UnlimitedLevelChangeEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final int oldLevel;
    private final int newLevel;
    private final long oldExp;
    private final long newExp;
    private final String reason;
    private boolean cancelled;

    public UnlimitedLevelChangeEvent(Player player, int oldLevel, int newLevel, long oldExp, long newExp, String reason) {
        this.player = player;
        this.oldLevel = oldLevel;
        this.newLevel = newLevel;
        this.oldExp = oldExp;
        this.newExp = newExp;
        this.reason = reason == null ? "unknown" : reason;
    }

    public Player getPlayer() {
        return player;
    }

    public int getOldLevel() {
        return oldLevel;
    }

    public int getNewLevel() {
        return newLevel;
    }

    public long getOldExp() {
        return oldExp;
    }

    public long getNewExp() {
        return newExp;
    }

    /** 变化来源: exp / set / add / take / reset ... */
    public String getReason() {
        return reason;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        this.cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
