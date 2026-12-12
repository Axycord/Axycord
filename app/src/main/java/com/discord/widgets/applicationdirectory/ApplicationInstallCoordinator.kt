package com.discord.widgets.applicationdirectory

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.ActivityResultLauncher
import androidx.fragment.app.FragmentManager
import com.discord.R
import com.discord.api.applicationdirectory.ApplicationDirectoryApplication
import com.discord.api.applicationdirectory.ApplicationDirectoryApplication.Companion.GUILD_INSTALL
import com.discord.api.applicationdirectory.ApplicationDirectoryApplication.Companion.USER_INSTALL
import com.discord.api.permission.Permission
import com.discord.app.AppScreenRouter
import com.discord.models.guild.Guild
import com.discord.utilities.intent.ExternalUriPolicy
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.restSubscribeOn
import com.discord.utilities.rx.ui
import com.discord.utilities.uri.UriHandler
import com.discord.widgets.auth.WidgetOauth2Authorize
import com.discord.widgets.notice.WidgetNoticeDialog
import java.io.Serializable

object ApplicationInstallCoordinator {
    data class InstallRequest(
        val applicationId: Long,
        val scopes: List<String>?,
        val permissions: String?,
        val integrationType: Int,
        val guildId: Long? = null,
    ) : Serializable {
        fun authorizeParameters(): Map<String, String> = buildMap {
            put("client_id", applicationId.toString())
            scopes?.let { put("scope", it.joinToString(" ")) }
            put("integration_type", integrationType.toString())
            put("internal_referrer", "true")
            permissions?.let { put("permissions", it) }
            guildId?.let {
                put("guild_id", it.toString())
                put("disable_guild_select", "true")
            }
        }

        fun authorizeUri(): Uri = WidgetOauth2Authorize.authorizeUri(authorizeParameters())
    }

    fun install(
        context: Context,
        fragmentManager: FragmentManager,
        application: ApplicationDirectoryApplication,
        oauthLauncher: ActivityResultLauncher<Intent>?,
    ) {
        if (application.botDisabled == true || application.botQuarantined == true) {
            showMessage(context, fragmentManager, R.string.application_directory_not_installable)
            return
        }
        val requiresCodeGrant = application.integrationRequireCodeGrant == true || application.botRequireCodeGrant == true
        val customUrl = application.customInstallUrl
        val customDefault = customUrl?.let { defaultDiscordInstallQuery(application, it) }
        if (customUrl != null && customDefault == null) {
            val native = WidgetOauth2Authorize.nativeCustomInstallParameters(customUrl, application.id)
                ?.takeIf { !requiresCodeGrant || it["response_type"] == "code" && !it["redirect_uri"].isNullOrBlank() }
            if (native != null) {
                val uri = WidgetOauth2Authorize.authorizeUri(native)
                if (oauthLauncher == null) WidgetOauth2Authorize.launch(context, uri)
                else WidgetOauth2Authorize.launch(context, oauthLauncher, uri)
            } else if (ExternalUriPolicy.isAllowed(customUrl)) {
                UriHandler.handle(context, customUrl, forceExternal = true)
            } else showMessage(context, fragmentManager, R.string.application_directory_install_url_invalid)
            return
        }
        if (requiresCodeGrant) {
            val official = WidgetOauth2Authorize.authorizeUri(mapOf("client_id" to application.id.toString())).toString()
            UriHandler.handle(context, customUrl ?: official, forceExternal = true)
            return
        }
        if (customDefault != null && customDefault.keys != setOf("client_id")) {
            val type = customDefault["integration_type"]?.toIntOrNull() ?: GUILD_INSTALL
            val params = installRequest(application, type).authorizeParameters().toMutableMap()
            params.putAll(customDefault)
            val uri = WidgetOauth2Authorize.authorizeUri(params)
            if (oauthLauncher == null) WidgetOauth2Authorize.launch(context, uri)
            else WidgetOauth2Authorize.launch(context, oauthLauncher, uri)
            return
        }
        val types = installTargets(application)
        if (types.isEmpty()) {
            showMessage(context, fragmentManager, R.string.application_directory_not_installable)
            return
        }
        val intent = WidgetApplicationInstall.options(application, types.map { installRequest(application, it) })
        if (oauthLauncher == null) {
            AppScreenRouter.launch(context, WidgetApplicationInstall::class.java, intent)
        } else {
            AppScreenRouter.launchForResult(context, oauthLauncher, WidgetApplicationInstall::class.java, intent)
        }
    }

    /**
     * Installs from a bare `oauth2/authorize?client_id=` link or an app link card: like Discord, it
     * reads how the application installs from its public profile, then runs [install].
     */
    fun install(context: Context, fragmentManager: FragmentManager, applicationId: Long) {
        val api = RestAPI.applicationDirectoryApiOrNull
        if (api == null) {
            UriHandler.handle(context, WidgetOauth2Authorize.authorizeUri(mapOf("client_id" to applicationId.toString())).toString(),
                forceExternal = true)
            return
        }
        api.publicApplication(applicationId).restSubscribeOn().ui().appSubscribe(
            errorClass = ApplicationInstallCoordinator::class.java,
            context = context,
        ) { application ->
            if (!fragmentManager.isStateSaved && application.id == applicationId) {
                install(context, fragmentManager, application, null)
            }
        }
    }

    /**
     * A scope-less Discord install link delegates its defaults to the app's published install
     * metadata. Don't turn a custom OAuth request (state/redirect/PKCE) into a default grant.
     */
    internal fun defaultDiscordInstallQuery(application: ApplicationDirectoryApplication, url: String): Map<String, String>? {
        val query = WidgetOauth2Authorize.officialInstallQuery(url) ?: return null
        if (query["client_id"]?.toLongOrNull() != application.id || query.keys.any {
                it !in setOf("client_id", "integration_type", "permissions", "guild_id", "disable_guild_select")
            }
        ) return null
        val available = installTargets(application)
        if (query.keys == setOf("client_id")) {
            return query.takeIf {
                available.isNotEmpty() && available.all { type ->
                    type == USER_INSTALL || !application.installParams(type)?.scopes.isNullOrEmpty()
                }
            }
        }
        val type = query["integration_type"]?.let { it.toIntOrNull() ?: return null } ?: GUILD_INSTALL
        if (type !in available ||
            type == GUILD_INSTALL && application.installParams(type)?.scopes.isNullOrEmpty() ||
            type == USER_INSTALL && query.keys.any { it in setOf("permissions", "guild_id", "disable_guild_select") }
        ) return null
        val guildId = query["guild_id"]?.toLongOrNull()
        if ("guild_id" in query && guildId?.let { it > 0 } != true) return null
        if (query["disable_guild_select"]?.let { it !in setOf("true", "false") } == true ||
            query["disable_guild_select"] == "true" && guildId == null
        ) return null
        return query
    }

    internal fun installTargets(application: ApplicationDirectoryApplication): List<Int> =
        listOf(USER_INSTALL, GUILD_INSTALL).filter(application.supportedIntegrationTypes::contains)

    internal fun eligibleGuilds(
        guilds: Collection<Guild>,
        guildPermissions: Map<Long, Long>,
        userId: Long,
    ): List<Guild> = guilds.filter { guild ->
        guild.ownerId == userId || guildPermissions[guild.id]?.let {
            it and (Permission.ADMINISTRATOR or Permission.MANAGE_GUILD) != 0L
        } == true
    }.sortedBy { it.name.lowercase() }

    internal fun installRequest(
        application: ApplicationDirectoryApplication,
        integrationType: Int,
    ): InstallRequest {
        val params = application.installParams(integrationType)
        return InstallRequest(
            application.id,
            params?.scopes?.takeIf { it.isNotEmpty() },
            params?.permissions,
            integrationType,
        )
    }

    internal fun selectTarget(
        context: Context,
        request: InstallRequest,
        oauthLauncher: ActivityResultLauncher<Intent>,
    ) {
        WidgetOauth2Authorize.launch(context, oauthLauncher, request.authorizeUri())
    }

    private fun showMessage(context: Context, fragmentManager: FragmentManager, message: Int) {
        WidgetNoticeDialog.Builder(context)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok)
            .setCancelable(true)
            .show(fragmentManager)
    }
}
