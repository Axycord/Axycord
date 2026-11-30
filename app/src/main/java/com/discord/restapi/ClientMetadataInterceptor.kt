package com.discord.restapi

import com.discord.utilities.analytics.AnalyticSuperProperties
import java.util.TimeZone
import okhttp3.Interceptor
import okio.ByteString.Companion.encodeUtf8

/** Client identity every request carries, authenticated or not. */
object ClientMetadataInterceptor : Interceptor {
    // Discord currently exposes this API to the web client; RN context receives 404/code 0.
    // Verified against the public web client and the same authenticated transport on device.
    private val badgePath = Regex("^/api/v[0-9]+/users/(?:@me|[0-9]+)/badges(?:/(?:[0-9]+|settings))?$")
    private val profilePath = Regex("^/api/v[0-9]+/users/[0-9]+/profile$")
    private val badgeProperties = """{"os":"Windows","browser":"Chrome","device":"","system_locale":"en-US","release_channel":"stable","client_build_number":681709}""".encodeUtf8().base64()

    override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
        val request = chain.request()
        val badgeRequest = badgePath.matches(request.url.encodedPath) ||
            (request.method == "GET" && profilePath.matches(request.url.encodedPath))
        return chain.proceed(chain.request().newBuilder()
            .header("User-Agent", AnalyticSuperProperties.USER_AGENT)
            .header("X-Super-Properties", if (badgeRequest) badgeProperties else AnalyticSuperProperties.superPropertiesStringBase64)
            .header("X-Discord-Timezone", TimeZone.getDefault().id)
            .build())
    }
}
