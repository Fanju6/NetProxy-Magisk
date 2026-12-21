package com.fanjv.netproxy.core.api

import kotlinx.serialization.Serializable

@Serializable
data class ApiConnection(
    val address: String,
    val secret: String,
) {
    fun validate(): ApiConnection {
        validateConnectionAddress(address)
        if (!isValidSecret(secret)) throw ModuleApiException("api.secret_invalid", "API 密钥格式无效")
        return this
    }

    override fun toString() = "ApiConnection(address=$address)"

    companion object {
        val Default = ApiConnection("http://127.0.0.1:9090", "NETPROXY")
        private val secretPattern = Regex("[A-Za-z0-9._~+/-]{8,256}")
        fun isValidSecret(secret: String) = secret.isEmpty() || secret.matches(secretPattern)
    }
}
