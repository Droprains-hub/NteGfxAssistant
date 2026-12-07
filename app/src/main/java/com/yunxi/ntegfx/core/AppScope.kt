package com.yunxi.ntegfx.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * 应用级后台作用域：写注入开关/目标帧率这类关键动作不能绑在 ViewModel 上。
 *
 * 之前用 viewModelScope 写控制文件，用户点完 120 立刻退出 App 时协程会被取消，
 * 结果 DataStore 已经是 120，但游戏里的 enabled 仍是 0，模块一直不注入。
 */
object AppScope : CoroutineScope by CoroutineScope(SupervisorJob() + Dispatchers.IO)
