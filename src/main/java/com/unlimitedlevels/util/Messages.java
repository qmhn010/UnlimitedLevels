package com.unlimitedlevels.util;

import com.unlimitedlevels.config.Settings;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;

/** 统一处理颜色翻译、前缀与占位符替换。 */
public final class Messages {

    private final Settings settings;

    public Messages(Settings settings) {
        this.settings = settings;
    }

    public String color(String text) {
        return ChatColor.translateAlternateColorCodes('&', text == null ? "" : text);
    }

    public String prefix() {
        return color(settings.rawMessage("prefix", ""));
    }

    /** 取一条消息并翻译颜色，不做前缀拼接。 */
    public String plain(String key, String def, String... replacements) {
        return replace(color(settings.rawMessage(key, def)), replacements);
    }

    /** 取一条消息，翻译颜色并拼接前缀。 */
    public String prefixed(String key, String def, String... replacements) {
        return prefix() + plain(key, def, replacements);
    }

    public void send(CommandSender sender, String key, String def, String... replacements) {
        sender.sendMessage(prefixed(key, def, replacements));
    }

    public void sendRaw(CommandSender sender, String text) {
        sender.sendMessage(color(text));
    }

    /** 把 %key% 替换为 value（成对传入）。 */
    public static String replace(String text, String... replacements) {
        if (text == null || replacements == null || replacements.length < 2) {
            return text;
        }
        String result = text;
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            if (replacements[i] == null) {
                continue;
            }
            result = result.replace(replacements[i], replacements[i + 1] == null ? "" : replacements[i + 1]);
        }
        return result;
    }
}
