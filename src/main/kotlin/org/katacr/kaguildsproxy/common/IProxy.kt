package org.katacr.kaguildsproxy.common

/**
 * 抽象代理接口，用于统一Velocity和BungeeCord的API差异
 */
interface IProxy {
    /**
     * 初始化代理
     */
    fun initialize()

    /**
     * 获取代理服务器名称
     */
    fun getName(): String

    /**
     * 获取日志记录器
     */
    fun getLogger(): Any

    /**
     * 注册插件消息通道
     */
    fun registerChannel(channel: String)

    /**
     * 获取所有后端服务器
     */
    fun getAllServers(): List<IServerInfo>

    /**
     * 调度延迟任务
     */
    fun scheduleTask(runnable: Runnable, delayMillis: Long)

    /**
     * 获取玩家当前连接的服务器
     */
    fun getPlayerServer(player: IPlayer): IServerInfo?

    /**
     * 打印信息日志
     */
    fun info(message: String)

    /**
     * 打印错误日志
     */
    fun error(message: String, error: Throwable?)
}

/**
 * 抽象服务器信息接口
 */
interface IServerInfo {
    /**
     * 获取服务器名称
     */
    fun getName(): String

    /**
     * 发送插件消息
     */
    fun sendPluginMessage(channel: String, data: ByteArray)
}

/**
 * 抽象玩家接口
 */
interface IPlayer {
    /**
     * 获取玩家名称
     */
    fun getUsername(): String

    /**
     * 获取当前连接的服务器
     */
    fun getCurrentServer(): IServerInfo?

    /**
     * 发送插件消息
     */
    fun sendPluginMessage(channel: String, data: ByteArray)
}
