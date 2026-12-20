package com.fanjv.netproxy.feature.proxy.presentation

class PolicyDisplayPreferences(
    val getInt: (String, Int) -> Int,
    val putInt: (String, Int) -> Unit,
)
