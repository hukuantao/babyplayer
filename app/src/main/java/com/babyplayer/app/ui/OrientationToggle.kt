package com.babyplayer.app.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration

/** 手动在横屏 / 竖屏之间切换，不依赖手机的“自动旋转”开关。 */
internal fun Activity.toggleOrientation() {
    requestedOrientation =
        if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        else
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
}

/** 恢复跟随系统方向（退出播放、回到主页时用，避免把整个 App 锁在一个方向）。 */
internal fun Activity.followSystemOrientation() {
    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
}
