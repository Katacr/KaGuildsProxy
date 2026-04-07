package org.katacr.kaguildsproxy.velocity

import com.google.inject.Inject
import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.connection.DisconnectEvent
import com.velocitypowered.api.event.connection.PluginMessageEvent
import com.velocitypowered.api.event.connection.PostLoginEvent
import com.velocitypowered.api.event.player.ServerPostConnectEvent
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent
import com.velocitypowered.api.proxy.Player
import com.velocitypowered.api.proxy.ProxyServer
import com.velocitypowered.api.proxy.ServerConnection
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier
import org.katacr.kaguildsproxy.common.*
import org.slf4j.Logger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import com.velocitypowered.api.proxy.server.RegisteredServer
import com.velocitypowered.api.proxy.messages.ChannelIdentifier

/**
 * Velocity版本的主类
 */
@Suppress("UNUSED")
class KaGuildsProxyVelocity @Inject constructor(private val server: ProxyServer, private val logger: Logger) {
    @Suppress("PrivatePropertyName")
    private val IDENTIFIER = MinecraftChannelIdentifier.from("kaguilds:chat")
    private lateinit var proxyImpl: VelocityProxy

    @Subscribe
    fun onProxyInitialization(@Suppress("UNUSED_PARAMETER") event: ProxyInitializeEvent) {
        proxyImpl = VelocityProxy(server, logger, IDENTIFIER)
        proxyImpl.initialize()
        logger.info("KaGuildsProxy 已启动 (Velocity)，跨服通讯通道已就绪！")
    }

    @Subscribe
    fun onPlayerLogin(event: PostLoginEvent) {
        val player = event.player
        proxyImpl.scheduleTask({
            updatePlayerServer(player)
        }, 200)
    }

    @Subscribe
    fun onServerSwitch(event: ServerPostConnectEvent) {
        val player = event.player
        val serverInfo = event.player.currentServer.get().server
        proxyImpl.handleServerSwitch(player.username, serverInfo.serverInfo.name)
    }

    @Subscribe
    fun onPlayerDisconnect(event: DisconnectEvent) {
        proxyImpl.handlePlayerDisconnect(event.player.username)
    }

    @Subscribe
    fun onPluginMessage(event: PluginMessageEvent) {
        proxyImpl.handlePluginMessage(event.identifier, event.source, event.data)
    }

    private fun updatePlayerServer(player: Player) {
        val currentServer = player.currentServer.orElse(null)
        if (currentServer != null) {
            val serverId = currentServer.server.serverInfo.name
            proxyImpl.updatePlayerServer(player.username, serverId)
        }
    }
}

/**
 * Velocity代理实现
 */
class VelocityProxy(private val server: ProxyServer, private val logger: Logger, private val identifier: MinecraftChannelIdentifier) : IProxy {
    private val onlinePlayers = ConcurrentHashMap<String, String>()

    override fun initialize() {
        server.channelRegistrar.register(identifier)
    }

    override fun getName(): String = "Velocity"

    override fun getLogger(): Any = logger

    override fun registerChannel(channel: String) {
        server.channelRegistrar.register(identifier)
    }

    override fun getAllServers(): List<IServerInfo> {
        return server.allServers.map { VelocityServerInfo(it) }
    }

    override fun scheduleTask(runnable: Runnable, delayMillis: Long) {
        server.scheduler.buildTask(this, runnable).delay(delayMillis, TimeUnit.MILLISECONDS).schedule()
    }

    override fun getPlayerServer(player: IPlayer): IServerInfo? {
        if (player is VelocityPlayer) {
            val serverConnection = player.player.currentServer.orElse(null)
            // ServerConnection.server返回的是RegisteredServer
            return if (serverConnection != null) {
                VelocityServerInfo(serverConnection.server)
            } else null
        }
        return null
    }

    override fun info(message: String) {
        logger.info(message)
    }

    override fun error(message: String, error: Throwable?) {
        if (error != null) {
            logger.error(message, error)
        } else {
            logger.error(message)
        }
    }

    @Suppress("UNUSED")
    fun getOnlinePlayers(): ConcurrentHashMap<String, String> = onlinePlayers

    @Suppress("UNUSED")
    fun getIdentifier(): MinecraftChannelIdentifier = identifier

    fun handleServerSwitch(playerName: String, serverName: String) {
        val previousServer = onlinePlayers.put(playerName, serverName)
        if (previousServer != serverName) {
            broadcastOnlinePlayerList()
        }
    }

    fun handlePlayerDisconnect(playerName: String) {
        val removed = onlinePlayers.remove(playerName)
        if (removed != null) {
            broadcastOnlinePlayerList()
        }
    }

    fun handlePluginMessage(identifier: ChannelIdentifier, source: Any, data: ByteArray) {
        if (identifier != getIdentifier()) return

        var forwardedCount = 0
        server.allServers.forEach { targetServer ->
            if (source !is ServerConnection || source.server.serverInfo.name != targetServer.serverInfo.name) {
                targetServer.sendPluginMessage(getIdentifier(), data)
                forwardedCount++
            }
        }
    }

    fun updatePlayerServer(playerName: String, serverId: String) {
        onlinePlayers[playerName] = serverId
        broadcastOnlinePlayerList()
    }

    private fun broadcastOnlinePlayerList() {
        val out = java.io.ByteArrayOutputStream()
        val dos = java.io.DataOutputStream(out)
        try {
            dos.writeUTF("OnlinePlayersList")
            dos.writeInt(onlinePlayers.size)
            onlinePlayers.forEach { (playerName, serverId) ->
                dos.writeUTF(playerName)
                dos.writeUTF(serverId)
            }
            dos.flush()

            server.allServers.forEach { bukkitServer ->
                bukkitServer.sendPluginMessage(identifier, out.toByteArray())
            }

        } catch (e: Exception) {
            logger.error("广播在线玩家列表失败", e)
        }
    }
}

/**
 * Velocity服务器信息包装类
 */
class VelocityServerInfo(private val serverInfo: RegisteredServer) : IServerInfo {
    override fun getName(): String = serverInfo.serverInfo.name

    override fun sendPluginMessage(channel: String, data: ByteArray) {
        // Velocity需要MinecraftChannelIdentifier
        val identifier = MinecraftChannelIdentifier.from(channel)
        serverInfo.sendPluginMessage(identifier, data)
    }
}

/**
 * Velocity玩家包装类
 */
class VelocityPlayer(val player: Player) : IPlayer {
    override fun getUsername(): String = player.username

    override fun getCurrentServer(): IServerInfo? {
        val serverConnection = player.currentServer.orElse(null)
        // ServerConnection.server返回的是RegisteredServer
        return if (serverConnection != null) {
            VelocityServerInfo(serverConnection.server)
        } else null
    }

    override fun sendPluginMessage(channel: String, data: ByteArray) {
        val identifier = MinecraftChannelIdentifier.from(channel)
        player.sendPluginMessage(identifier, data)
    }
}
