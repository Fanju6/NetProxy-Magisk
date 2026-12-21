package com.fanjv.netproxy.core.ui.component

import android.os.Build

internal actual fun platformSupportsGlassBlur(): Boolean = Build.VERSION.SDK_INT >= 33
internal actual fun platformSupportsBackdrop(): Boolean = Build.VERSION.SDK_INT >= 31
