package org.katacr.kaguildsproxy

import com.google.inject.Inject
import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.connection.DisconnectEvent
import com.velocitypowered.api.event.connection.PluginMessageEvent
import com.velocitypowered.api.event.connection.PostLoginEvent
import com.velocitypowered.api.event.player.ServerPostConnectEvent
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent
import com.velocitypowered.api.proxy.Player
import com.velocitypowered.api.proxy.ProxyServer
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier
import org.slf4j.Logger
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class KaGuildsProxy @Inject constructor(private val server: ProxyServer, private val logger: Logger) {
    private val IDENTIFIER = MinecraftChannelIdentifier.from("kaguilds:chat")

    // 维护在线玩家列表：Map<玩家名, 服务器ID>
    private val onlinePlayers = ConcurrentHashMap<String, String>()

    @Subscribe
    fun onProxyInitialization(event: ProxyInitializeEvent) {
        server.channelRegistrar.register(IDENTIFIER)
        logger.info("KaGuildsProxy 已启动，跨服通讯通道已就绪！")
    }

    // 玩家登录到代理时
    @Subscribe
    fun onPlayerLogin(event: PostLoginEvent) {
        val player = event.player

        // 延迟一下，确保玩家已连接到服务器
        server.scheduler.buildTask(this, Runnable {
            updatePlayerServer(player)
        }).delay(200, TimeUnit.MILLISECONDS).schedule()
    }

    // 玩家连接到具体服务器后（包括首次登录和服务器切换）
    @Subscribe
    fun onServerSwitch(event: ServerPostConnectEvent) {
        val player = event.player
        val serverInfo = event.player.currentServer.get().serverInfo

        // 更新玩家服务器信息
        val previousServer = onlinePlayers.put(player.username, serverInfo.name)

        // 只有当服务器发生变化时才广播（避免重复）
        if (previousServer != serverInfo.name) {

            broadcastOnlinePlayerList()
        }
    }

    // 玩家离开代理时
    @Subscribe
    fun onPlayerDisconnect(event: DisconnectEvent) {
        val playerName = event.player.username

        // 从在线列表中移除
        val removed = onlinePlayers.remove(playerName)
        if (removed != null) {
            broadcastOnlinePlayerList()
        }
    }

    @Subscribe
    fun onPluginMessage(event: PluginMessageEvent) {
        if (event.identifier != IDENTIFIER) return

        // 将消息转发给所有服务器（除了发送者）
        var forwardedCount = 0
        server.allServers.forEach { targetServer ->
            if (targetServer != event.source) {
                targetServer.sendPluginMessage(IDENTIFIER, event.data)
                forwardedCount++
            }
        }
    }

    /**
     * 更新玩家所在的服务器
     */
    private fun updatePlayerServer(player: Player) {
        val currentServer = player.currentServer.orElse(null)
        if (currentServer != null) {
            val serverId = currentServer.serverInfo.name
            onlinePlayers[player.username] = serverId
            broadcastOnlinePlayerList()
        }
    }

    /**
     * 广播完整的在线玩家列表到所有Bukkit服务器
     */
    private fun broadcastOnlinePlayerList() {
        val out = ByteArrayOutputStream()
        val dos = DataOutputStream(out)
        try {
            dos.writeUTF("OnlinePlayersList")

            // 写入玩家数量
            dos.writeInt(onlinePlayers.size)

            // 写入每个玩家的信息
            onlinePlayers.forEach { (playerName, serverId) ->
                dos.writeUTF(playerName)
                dos.writeUTF(serverId)
            }
            dos.flush()

            // 发送给所有Bukkit服务器
            server.allServers.forEach { bukkitServer ->
                bukkitServer.sendPluginMessage(IDENTIFIER, out.toByteArray())
            }
            onlinePlayers.forEach { (name, server) ->
                logger.info("  - $name ($server)")
            }
        } catch (e: Exception) {
            logger.error("广播在线玩家列表失败", e)
        }
    }
}