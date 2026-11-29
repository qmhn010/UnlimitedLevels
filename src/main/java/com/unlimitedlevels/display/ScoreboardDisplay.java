package com.unlimitedlevels.display;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.ArrayList;
import java.util.List;

/**
 * 侧边栏显示的封装。
 * 1.8 ~ 1.12 的计分板靠“队伍前缀 + 后缀”上色，单行最多 16 + 16 个字符。
 */
public final class ScoreboardDisplay {

    private static final int MAX_PART_LENGTH = 16;
    private static final int MAX_TITLE_LENGTH = 32;

    private final Scoreboard scoreboard;
    private final Objective objective;
    private final List<String> entries = new ArrayList<String>();
    private final List<Team> teams = new ArrayList<Team>();
    private final int lineCount;

    public ScoreboardDisplay(String objectiveName, int lineCount) {
        this.lineCount = Math.max(1, lineCount);
        this.scoreboard = Bukkit.getScoreboardManager().getNewScoreboard();
        this.objective = scoreboard.registerNewObjective(objectiveName, "dummy");
        objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        objective.setDisplayName(ChatColor.GOLD.toString() + ChatColor.BOLD + "Level");
        for (int i = 0; i < this.lineCount; i++) {
            // 用两个不可见的颜色代码组成唯一的 entry，玩家看不到 entry 本身，只看到队伍前缀/后缀
            String entry = ChatColor.values()[(i / 16) % 16].toString()
                    + ChatColor.values()[i % 16].toString()
                    + ChatColor.RESET;
            entries.add(entry);
            Team team = scoreboard.registerNewTeam("ul_line_" + i);
            team.addEntry(entry);
            teams.add(team);
        }
    }

    public Scoreboard getScoreboard() {
        return scoreboard;
    }

    public void update(String title, List<String> lines) {
        String safeTitle = title == null ? "" : title;
        if (safeTitle.length() > MAX_TITLE_LENGTH) {
            safeTitle = safeTitle.substring(0, MAX_TITLE_LENGTH);
        }
        if (!safeTitle.equals(objective.getDisplayName())) {
            objective.setDisplayName(safeTitle);
        }
        for (int i = 0; i < lineCount; i++) {
            String line = lines != null && i < lines.size() ? lines.get(i) : "";
            String[] parts = split(line);
            Team team = teams.get(i);
            if (!parts[0].equals(team.getPrefix())) {
                team.setPrefix(parts[0]);
            }
            if (!parts[1].equals(team.getSuffix())) {
                team.setSuffix(parts[1]);
            }
            objective.getScore(entries.get(i)).setScore(lineCount - i);
        }
    }

    public void unregister() {
        for (Team team : teams) {
            try {
                team.unregister();
            } catch (Throwable ignored) {
                // 忽略
            }
        }
        teams.clear();
        try {
            objective.unregister();
        } catch (Throwable ignored) {
            // 忽略
        }
    }

    /** 把一行文本切成“前缀 + 后缀”，并在后缀上续接前缀最后的颜色代码。 */
    static String[] split(String line) {
        if (line == null) {
            return new String[]{"", ""};
        }
        if (line.length() <= MAX_PART_LENGTH) {
            return new String[]{line, ""};
        }
        int cut = MAX_PART_LENGTH;
        if (line.charAt(cut - 1) == ChatColor.COLOR_CHAR) {
            cut--;
        }
        String prefix = line.substring(0, cut);
        String colors = ChatColor.getLastColors(prefix);
        if (colors == null) {
            colors = "";
        }
        // 续接的颜色代码也要占用 16 字符额度，否则前缀 + 后缀会超长被客户端截断
        int maxSuffix = MAX_PART_LENGTH - colors.length();
        if (maxSuffix < 0) {
            maxSuffix = 0;
        }
        String suffix = line.substring(cut);
        if (suffix.length() > maxSuffix) {
            suffix = suffix.substring(0, maxSuffix);
        }
        return new String[]{prefix, colors + suffix};
    }
}
