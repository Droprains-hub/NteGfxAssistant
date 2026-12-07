package com.yunxi.ntegfx.xposed

/**
 * 游戏进程内的 JNI 读写入口。
 *
 * 模块被 LSPosed 注入游戏进程后，`/proc/self/mem` 受 SELinux 限制不一定能直接 open，
 * 因此把写入做成同进程内的一次指针赋值：目标页是 rw-p，进程对自己的内存有写权限。
 *
 * [callSetTargetFrameRate] 直接调用 `libunity.so` 里的 `Application::set_targetFrameRate`，
 * 这是让引擎重新计算并下发帧间隔的唯一可靠方式。
 */
class AzurNative {
    external fun unityBase(target: Long, cached: Long, codeStart: Long, codeEnd: Long): Long
    external fun readInt(addr: Long): Int
    external fun readPtr(addr: Long): Long
    external fun writeInt(addr: Long, value: Int): Boolean
    external fun callSetTargetFrameRate(fnAddr: Long, value: Int): Boolean
    external fun callSetResolution(fnAddr: Long, width: Int, height: Int, fullscreen: Int): Boolean
    external fun callScreenSetResolution(base: Long, width: Int, height: Int, fullscreen: Int): Boolean
    external fun screenRequested(base: Long): Long
    external fun screenCurrent(base: Long): Long
}
