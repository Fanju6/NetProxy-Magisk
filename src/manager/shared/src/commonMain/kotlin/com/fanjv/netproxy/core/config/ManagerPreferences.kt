package com.fanjv.netproxy.core.config

class ManagerPreferences(
    val getInt: (String, Int) -> Int,
    val putInt: (String, Int) -> Unit,
) {
    var updateChannel: UpdateChannel
        get() = if (getInt("update_channel", 0) == 1) UpdateChannel.Nightly else UpdateChannel.Stable
        set(value) = putInt("update_channel", if (value == UpdateChannel.Nightly) 1 else 0)
}
