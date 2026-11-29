package com.unlimitedlevels.data;

import com.unlimitedlevels.config.Settings;

import java.util.UUID;

/**
 * 单个玩家的自定义等级数据。等级用 int、经验用 long 保存，
 * 配合 config 中 max-level: -1 即可突破原版 32767 / 21863 之类的上限。
 */
public final class PlayerData {

    private final UUID uuid;
    private String name;
    private int level;
    private long exp;
    /** null = 跟随全局配置；true/false = 该玩家的独立设置 */
    private Boolean hideVanillaBar;

    public PlayerData(UUID uuid, String name) {
        this.uuid = uuid;
        this.name = name == null ? "" : name;
    }

    public UUID getUuid() {
        return uuid;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name == null ? "" : name;
    }

    public int getLevel() {
        return level;
    }

    public void setLevel(int level) {
        this.level = Math.max(0, level);
    }

    public long getExp() {
        return exp;
    }

    public void setExp(long exp) {
        this.exp = Math.max(0L, exp);
    }

    public Boolean getHideVanillaBarOverride() {
        return hideVanillaBar;
    }

    public void setHideVanillaBar(Boolean hideVanillaBar) {
        this.hideVanillaBar = hideVanillaBar;
    }

    /** 该玩家当前是否要屏蔽原版经验条。 */
    public boolean isHideVanillaBar(Settings settings) {
        return hideVanillaBar == null ? settings.hideVanillaBar : hideVanillaBar.booleanValue();
    }

    /** 生成一份快照，供异步保存使用。 */
    public PlayerData copy() {
        PlayerData copy = new PlayerData(uuid, name);
        copy.level = level;
        copy.exp = exp;
        copy.hideVanillaBar = hideVanillaBar;
        return copy;
    }
}
