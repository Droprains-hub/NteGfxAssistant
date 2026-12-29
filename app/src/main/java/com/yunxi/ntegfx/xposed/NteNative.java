package com.yunxi.ntegfx.xposed;

/**
 * 《异环》进程内载荷 libnte_hook.so 的 JNI 入口。
 *
 * <p>库由 LSPosed 模块在游戏主进程里从模块 APK 的 assets/hook/arm64-v8a 解出，
 * 用绝对路径 System.load 加载；游戏控件在 UE 设置回调内更新，限帧写入由工作线程完成。</p>
 */
public final class NteNative {
    private NteNative() {}

    /** @return 0 表示工作线程已启动，负值为初始化失败。 */
    public static native int start(String packageName);

    /** 目标帧率；载荷拿到后每秒回写一次 t.MaxFPS，0 表示不接管。 */
    public static native void setMaxFps(int fps);

    /** 仅菜单模式返回选中的帧率。-1 为不限制，0 为释放窗口刷新率请求。 */
    public static native int menuFrameRate();

    public static native void stop();
}
