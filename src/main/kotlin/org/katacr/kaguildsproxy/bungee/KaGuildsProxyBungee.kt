package org.katacr.kaguildsproxy.bungee

import net.md_5.bungee.api.ProxyServer
import net.md_5.bungee.api.connection.ProxiedPlayer
import net.md_5.bungee.api.connection.Server
import net.md_5.bungee.api.plugin.Plugin
import net.md_5.bungee.api.event.*
import net.md_5.bungee.api.plugin.Listener as BungeeListenerInterface
import org.katacr.kaguildsproxy.common.*
import java.util.concurrent.ConcurrentHashMap

/**
 * BungeeCord版本的主类
 */
class KaGuildsProxyBungee : Plugin() {
    @Suppress("PrivatePropertyName")
    private val CHANNEL = "kaguilds:chat"
    private lateinit var proxyImpl: BungeeProxy

    override fun onEnable() {
        proxyImpl = BungeeProxy(this, CHANNEL)
        proxyImpl.initialize()

        // 注册事件监听器
        proxy.pluginManager.registerListener(this, BungeeListener(proxyImpl))

        proxyImpl.info("KaGuildsProxy 已启动 (BungeeCord)，跨服通讯通道已就绪！")
    }
}

/**
 * BungeeCord代理实现
 */
class BungeeProxy(private val plugin: Plugin, private val channel: String) : IProxy {
    private val proxy: ProxyServer = plugin.proxy
    private val onlinePlayers = ConcurrentHashMap<String, String>()

    override fun initialize() {
        proxy.registerChannel(channel)
    }

    override fun getName(): String = "BungeeCord"

    override fun getLogger(): Any = plugin.logger

    override fun registerChannel(channel: String) {
        proxy.registerChannel(channel)
    }

    override fun getAllServers(): List<IServerInfo> {
        return proxy.servers.values.map { BungeeServerInfo(it) }
    }

    override fun scheduleTask(runnable: Runnable, delayMillis: Long) {
        proxy.scheduler.schedule(plugin, runnable, delayMillis / 50, 0, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    override fun getPlayerServer(player: IPlayer): IServerInfo? {
        if (player is BungeePlayer) {
            val server = player.player.server
            if (server != null) {
                return BungeeServerInfo(server.info)
            }
        }
        return null
    }

    override fun info(message: String) {
        plugin.logger.info(message)
    }

    override fun error(message: String, error: Throwable?) {
        if (error != null) {
            plugin.logger.severe("$message: ${error.message}")
            error.printStackTrace()
        } else {
            plugin.logger.severe(message)
        }
    }

    fun getOnlinePlayers(): ConcurrentHashMap<String, String> = onlinePlayers

    fun getChannel(): String = channel

    fun getProxyServer(): ProxyServer = proxy
}

/**
 * BungeeCord服务器信息包装类
 */
class BungeeServerInfo(private val serverInfo: net.md_5.bungee.api.config.ServerInfo) : IServerInfo {
    override fun getName(): String = serverInfo.name

    override fun sendPluginMessage(channel: String, data: ByteArray) {
        serverInfo.sendData(channel, data)
    }
}

/**
 * BungeeCord玩家包装类
 */
class BungeePlayer(val player: ProxiedPlayer) : IPlayer {
    override fun getUsername(): String = player.name

    override fun getCurrentServer(): IServerInfo? {
        val server = player.server
        return if (server != null) BungeeServerInfo(server.info) else null
    }

    override fun sendPluginMessage(channel: String, data: ByteArray) {
        player.sendData(channel, data)
    }
}

/**
 * BungeeCord事件监听器
 */
class BungeeListener(private val proxyImpl: BungeeProxy) : BungeeListenerInterface {
    private val onlinePlayers = proxyImpl.getOnlinePlayers()

    @net.md_5.bungee.event.EventHandler
    fun onPlayerLogin(event: PostLoginEvent) {
        val player = event.player

        // 延迟一下，确保玩家已连接到服务器
        proxyImpl.scheduleTask({
            updatePlayerServer(player)
        }, 200)
    }

    @net.md_5.bungee.event.EventHandler
    fun onServerSwitch(event: ServerConnectedEvent) {
        val player = event.player
        val serverName = event.server.info.name

        // 更新玩家服务器信息
        val previousServer = onlinePlayers.put(player.name, serverName)

        // 只有当服务器发生变化时才广播（避免重复）
        if (previousServer != serverName) {
            broadcastOnlinePlayerList()
        }
    }

    @net.md_5.bungee.event.EventHandler
    fun onPlayerDisconnect(event: PlayerDisconnectEvent) {
        val playerName = event.player.name

        // 从在线列表中移除
        val removed = onlinePlayers.remove(playerName)
        if (removed != null) {
            broadcastOnlinePlayerList()
        }
    }

    @net.md_5.bungee.event.EventHandler
    fun onPluginMessage(event: PluginMessageEvent) {
        if (event.tag != proxyImpl.getChannel()) return

        // 将消息转发给所有服务器（除了发送者）
        proxyImpl.getProxyServer().servers.forEach { (name, server) ->
            if (event.sender is Server) {
                val senderServer = (event.sender as Server).info.name
                if (senderServer != name) {
                    server.sendData(proxyImpl.getChannel(), event.data)
                }
            }
        }
    }

    /**
     * 更新玩家所在的服务器
     */
    private fun updatePlayerServer(player: ProxiedPlayer) {
        val server = player.server
        if (server != null) {
            val serverId = server.info.name
            onlinePlayers[player.name] = serverId
            broadcastOnlinePlayerList()
        }
    }

    /**
     * 广播完整的在线玩家列表到所有Bukkit服务器
     */
    private fun broadcastOnlinePlayerList() {
        val out = java.io.ByteArrayOutputStream()
        val dos = java.io.DataOutputStream(out)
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
            proxyImpl.getProxyServer().servers.values.forEach { server ->
                server.sendData(proxyImpl.getChannel(), out.toByteArray())
            }

        } catch (e: Exception) {
            proxyImpl.error("广播在线玩家列表失败", e)
        }
    }
}
