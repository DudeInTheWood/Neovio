package com.nuvio.tv.core.network

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/** An outside service the user can cut off. [domains] covers each domain and its subdomains. */
enum class OutsideService(val id: String, val displayName: String, vararg val domains: String) {
    TORBOX("torbox", "Torbox", "torbox.app"),
    PREMIUMIZE("premiumize", "Premiumize", "premiumize.me"),
    REAL_DEBRID("realdebrid", "Real-Debrid", "real-debrid.com"),
    TRAKT("trakt", "Trakt", "trakt.tv"),
    SIMKL("simkl", "Simkl", "simkl.com", "simkl.in"),
    MDBLIST("mdblist", "MDBList", "mdblist.com"),
    TMDB("tmdb", "TMDB", "themoviedb.org"),
    YOUTUBE("youtube", "YouTube", "youtube.com", "youtu.be", "ytimg.com", "googlevideo.com"),
    GITHUB("github", "GitHub", "api.github.com");

    companion object {
        fun forHost(host: String): OutsideService? = entries.firstOrNull { service ->
            service.domains.any { host.equals(it, ignoreCase = true) || host.endsWith(".$it", ignoreCase = true) }
        }
    }
}

/**
 * Which outside services are switched off. Kept apart from sign-ins, so switching one off and on again
 * does not sign the user out. Device-wide, and readable from any thread while a request is being made.
 */
object ServiceSwitches {
    private const val KEY_OFF = "off"
    private var preferences: SharedPreferences? = null
    private val mutableOff = MutableStateFlow(emptySet<String>())
    val off: StateFlow<Set<String>> = mutableOff.asStateFlow()

    fun init(context: Context) {
        val stored = context.getSharedPreferences("service_switches", Context.MODE_PRIVATE)
        preferences = stored
        mutableOff.value = stored.getStringSet(KEY_OFF, null)?.toSet().orEmpty()
    }

    fun isOn(service: OutsideService): Boolean = service.id !in mutableOff.value

    @Synchronized
    fun setOn(service: OutsideService, on: Boolean) {
        val next = if (on) mutableOff.value - service.id else mutableOff.value + service.id
        mutableOff.value = next
        preferences?.edit()?.putStringSet(KEY_OFF, next)?.apply()
    }
}

class ServiceSwitchedOffException(service: OutsideService) :
    IOException("${service.displayName} is switched off in Settings")

/** Stops a request on the device when its service is switched off. Runs per hop, so redirects are covered too. */
object ServiceSwitchInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val service = OutsideService.forHost(chain.request().url.host)
        if (service != null) {
            if (!ServiceSwitches.isOn(service)) throw ServiceSwitchedOffException(service)
            // Fixed public service APIs support HTTPS. Arbitrary user sources and local
            // playback remain compatible with HTTP; this is not an app-wide ban.
            if (!chain.request().url.isHttps) throw IOException("${service.displayName} requires HTTPS")
        }
        return chain.proceed(chain.request())
    }
}
