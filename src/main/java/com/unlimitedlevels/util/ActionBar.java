package com.unlimitedlevels.util;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * 跨版本（1.8.8 ~ 1.12.2）向玩家发送“物品栏上方”提示（ActionBar）。
 *
 * <p>不使用任何编译期 NMS 依赖，全部通过反射完成，因此在 1.8.8 编译的插件
 * 可以直接丢到 1.9 / 1.10 / 1.11 / 1.12 服务端运行。反射失败时自动降级为普通聊天消息。</p>
 */
public final class ActionBar {

    private final Plugin plugin;
    private boolean supported = true;

    private Method getHandleMethod;
    private Field playerConnectionField;
    private Method sendPacketMethod;
    private Constructor<?> packetConstructor;
    private Constructor<?> componentConstructor;
    private Object positionArgument;

    public ActionBar(Plugin plugin) {
        this.plugin = plugin;
        setup();
    }

    /** 反射初始化全部 NMS 句柄。 */
    private void setup() {
        try {
            String packageName = Bukkit.getServer().getClass().getPackage().getName();
            String version = packageName.substring(packageName.lastIndexOf('.') + 1);
            String nms = "net.minecraft.server." + version + ".";

            Class<?> componentTextClass = Class.forName(nms + "ChatComponentText");
            Class<?> packetClass = Class.forName(nms + "PacketPlayOutChat");
            componentConstructor = componentTextClass.getConstructor(String.class);

            // 1.8 ~ 1.11: (IChatBaseComponent, byte) —— byte 2 = ActionBar
            packetConstructor = findConstructor(packetClass, componentTextClass, byte.class);
            if (packetConstructor != null) {
                positionArgument = Byte.valueOf((byte) 2);
            } else {
                // 1.12: (IChatBaseComponent, ChatMessageType) —— ChatMessageType.GAME_INFO = ActionBar
                for (Constructor<?> constructor : packetClass.getConstructors()) {
                    Class<?>[] types = constructor.getParameterTypes();
                    if (types.length != 2 || !types[0].isAssignableFrom(componentTextClass) || !types[1].isEnum()) {
                        continue;
                    }
                    Object enumValue = null;
                    try {
                        enumValue = types[1].getField("GAME_INFO").get(null);
                    } catch (Throwable ignored) {
                        // 该枚举没有 GAME_INFO，继续找
                    }
                    if (enumValue != null) {
                        packetConstructor = constructor;
                        positionArgument = enumValue;
                        break;
                    }
                }
            }
            if (packetConstructor == null) {
                // 兜底: (IChatBaseComponent, boolean true)
                packetConstructor = findConstructor(packetClass, componentTextClass, boolean.class);
                if (packetConstructor != null) {
                    positionArgument = Boolean.TRUE;
                }
            }

            if (packetConstructor == null || componentConstructor == null) {
                supported = false;
                plugin.getLogger().warning("当前服务端不支持反射发送 ActionBar，将改用聊天栏显示等级。");
            }
        } catch (Throwable throwable) {
            supported = false;
            plugin.getLogger().warning("ActionBar 反射初始化失败（" + throwable + "），将改用聊天栏显示等级。");
        }
    }

    private static Constructor<?> findConstructor(Class<?> packetClass, Class<?> componentClass, Class<?> secondType) {
        for (Constructor<?> constructor : packetClass.getConstructors()) {
            Class<?>[] types = constructor.getParameterTypes();
            if (types.length == 2 && types[0].isAssignableFrom(componentClass) && types[1] == secondType) {
                return constructor;
            }
        }
        return null;
    }

    public boolean isSupported() {
        return supported;
    }

    public void send(Player player, String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        if (!supported) {
            player.sendMessage(text);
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
            Object component = componentConstructor.newInstance(text);
            Object packet = packetConstructor.newInstance(component, positionArgument);
            sendPacketMethod.invoke(connection, packet);
        } catch (Throwable throwable) {
            supported = false;
            plugin.getLogger().warning("ActionBar 发送失败（" + throwable + "），已降级为聊天栏显示。");
            try {
                player.sendMessage(text);
            } catch (Throwable ignored) {
                // 忽略
            }
        }
    }
}
