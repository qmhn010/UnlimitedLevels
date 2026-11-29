package com.unlimitedlevels.util;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * 让「服务端等级是真的、客户端看到的却是 0 级 0 经验」。
 *
 * <p>客户端的等级和经验条完全由 {@code PacketPlayOutExperience} 决定，
 * 而 {@code Player#getLevel()} 是服务端字段。所以：
 * <ol>
 *   <li>正常把服务端等级写成真实值（其它插件读 {@code getLevel()} 一切正常）；</li>
 *   <li>把 {@code lastSentExp} 对齐成 {@code expTotal}，阻止原版每 tick 把真实等级发出去；</li>
 *   <li>自己发一个 {@code (0.0F, 0, 0)} 的 {@code PacketPlayOutExperience}。</li>
 * </ol>
 * 于是客户端不画等级数字、不画经验进度，但 addon / 其它插件读到的等级是真实的。</p>
 */
public final class ExpDisplay {

    private final Plugin plugin;
    private boolean supported = true;

    private Method getHandleMethod;
    private Field playerConnectionField;
    private Method sendPacketMethod;
    private Constructor<?> packetConstructor;
    private Field lastSentExpField;
    private Field expTotalField;

    public ExpDisplay(Plugin plugin) {
        this.plugin = plugin;
        setup();
    }

    private void setup() {
        try {
            String packageName = Bukkit.getServer().getClass().getPackage().getName();
            String version = packageName.substring(packageName.lastIndexOf('.') + 1);
            String nms = "net.minecraft.server." + version + ".";

            Class<?> packetClass = Class.forName(nms + "PacketPlayOutExperience");
            packetConstructor = packetClass.getConstructor(float.class, int.class, int.class);

            Class<?> entityPlayerClass = Class.forName(nms + "EntityPlayer");
            lastSentExpField = entityPlayerClass.getField("lastSentExp");
            expTotalField = entityPlayerClass.getField("expTotal");
        } catch (Throwable throwable) {
            supported = false;
            warn("隐藏原版等级所需的反射初始化失败（" + throwable + "），hide-vanilla-display 将不可用。");
        }
    }

    /** plugin 可能为 null（离线单元测试），这里统一兜底。 */
    private void warn(String message) {
        if (plugin != null) {
            plugin.getLogger().warning(message);
        }
    }

    public boolean isSupported() {
        return supported;
    }

    /**
     * 让客户端始终显示 0 级 0 经验，服务端等级/经验字段保持不变。
     */
    public void hide(Player player) {
        if (!supported || player == null) {
            return;
        }
        try {
            if (getHandleMethod == null) {
                getHandleMethod = player.getClass().getMethod("getHandle");
            }
            Object handle = getHandleMethod.invoke(player);
            if (playerConnectionField == null) {
                playerConnectionField = handle.getClass().getField("playerConnection");
            }
            Object connection = playerConnectionField.get(handle);
            if (sendPacketMethod == null) {
                for (Method method : connection.getClass().getMethods()) {
                    if (method.getName().equals("sendPacket") && method.getParameterTypes().length == 1) {
                        sendPacketMethod = method;
                        break;
                    }
                }
            }
            if (sendPacketMethod == null) {
                throw new IllegalStateException("找不到 PlayerConnection#sendPacket");
            }
            int expTotal = expTotalField.getInt(handle);
            // 关键：让原版 tick 认为「已经同步过了」，不要把真实等级发出去
            lastSentExpField.setInt(handle, expTotal);
            Object packet = packetConstructor.newInstance(0.0F, Integer.valueOf(expTotal), Integer.valueOf(0));
            sendPacketMethod.invoke(connection, packet);
        } catch (Throwable throwable) {
            supported = false;
            warn("隐藏原版等级失败（" + throwable + "），已停止该功能。");
        }
    }
}
