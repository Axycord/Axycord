package com.discord.widgets.applicationdirectory

import com.discord.api.applicationdirectory.ApplicationDirectoryApplication
import com.discord.api.applicationdirectory.ApplicationIntegrationTypeConfig
import com.discord.api.applicationdirectory.ApplicationInstallParams
import com.discord.api.permission.Permission
import com.discord.models.domain.ModelGuildIntegration
import com.google.gson.FieldNamingPolicy
import com.google.gson.GsonBuilder
import com.discord.models.guild.Guild
import com.discord.utilities.intent.DeepLinkParser
import com.discord.utilities.intent.DeepLinkRoute
import com.discord.utilities.intent.ExternalUriPolicy
import com.discord.utilities.intent.LinkParseResult
import com.discord.widgets.auth.WidgetOauth2Authorize
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import rx.schedulers.TestScheduler

class ApplicationDirectoryFlowTest {
    private val root = sequenceOf(File("."), File("..")).first { File(it, "app/src/main").isDirectory }

    @Test
    fun searchDebouncesAndOnlySubmitsTheLatestQuery() {
        val scheduler = TestScheduler()
        val calls = mutableListOf<Pair<String, Int?>>()
        val debouncer = ApplicationDirectorySearchDebouncer(scheduler) { query, category ->
            calls += query to category
        }

        debouncer.submit("a", null)
        debouncer.submit("apps", 5)
        scheduler.advanceTimeBy(299, TimeUnit.MILLISECONDS)
        assertTrue(calls.isEmpty())
        scheduler.advanceTimeBy(1, TimeUnit.MILLISECONDS)
        assertEquals(listOf("apps" to 5), calls)
        debouncer.clear()
    }

    @Test
    fun selectingCategoryCancelsPendingSearchWithTheOldCategory() {
        val scheduler = TestScheduler()
        val calls = mutableListOf<Pair<String, Int?>>()
        val debouncer = ApplicationDirectorySearchDebouncer(scheduler) { query, category ->
            calls += query to category
        }

        debouncer.submit("music", null)
        debouncer.submit("music", 2, immediate = true)
        scheduler.advanceTimeBy(500, TimeUnit.MILLISECONDS)
        assertEquals(listOf("music" to 2), calls)
        debouncer.clear()
    }

    @Test
    fun installRequestCarriesScopesPermissionsContextAndLockedGuild() {
        val request = ApplicationInstallCoordinator.InstallRequest(
            applicationId = 42,
            scopes = listOf("applications.commands", "bot"),
            permissions = "32",
            integrationType = 0,
            guildId = 99,
        ).authorizeParameters()

        assertEquals("applications.commands bot", request["scope"])
        assertEquals("32", request["permissions"])
        assertEquals("0", request["integration_type"])
        assertEquals("99", request["guild_id"])
        assertEquals("true", request["disable_guild_select"])
    }

    @Test
    fun integrationTypesComeFromConfigurationWithoutBotOrGuildInference() {
        val user = app(mapOf(1 to ApplicationIntegrationTypeConfig()))
        val guild = app(mapOf(0 to config("32")))
        val both = app(mapOf(0 to config("32"), 1 to config("0")))
        val neither = app(emptyMap())

        assertEquals(listOf(1), ApplicationInstallCoordinator.installTargets(user))
        assertEquals(listOf(0), ApplicationInstallCoordinator.installTargets(guild))
        assertEquals(listOf(1, 0), ApplicationInstallCoordinator.installTargets(both))
        assertTrue(ApplicationInstallCoordinator.installTargets(neither).isEmpty())
        assertNull(user.installParams(1))
    }

    @Test
    fun installedContextsCanOmitTheirInstallParams() {
        val application = ApplicationDirectoryApplication(
            id = 42,
            name = "App",
            integrationTypesConfig = mapOf(0 to null, 1 to null, 50 to null),
        )
        assertEquals(listOf(1, 0), ApplicationInstallCoordinator.installTargets(application))
        assertNull(ApplicationInstallCoordinator.installRequest(application, 1).scopes)
        assertNull(ApplicationInstallCoordinator.installRequest(application, 0).permissions)
    }

    @Test
    fun guildPermissionDisplayCannotHideUnknownOrInvalidBits() {
        val known = linkedSetOf(Permission.ADMINISTRATOR, Permission.MANAGE_GUILD)
        assertEquals(listOf(Permission.ADMINISTRATOR), WidgetOauth2Authorize.guildPermissionFlags("8", known))
        assertTrue(WidgetOauth2Authorize.guildPermissionFlags("0", known).orEmpty().isEmpty())
        assertNull(WidgetOauth2Authorize.guildPermissionFlags((Permission.KICK_MEMBERS or Permission.ADMINISTRATOR).toString(), known))
        assertNull(WidgetOauth2Authorize.guildPermissionFlags("-1", known))
    }

    @Test
    fun uncheckedAdministratorIsRemovedFromTheOutboundAuthorizationBody() {
        val original = WidgetOauth2Authorize.parse(mapOf(
            "client_id" to "42",
            "integration_type" to "0",
            "scope" to "bot applications.commands identify",
            "permissions" to (Permission.ADMINISTRATOR or Permission.MANAGE_GUILD).toString(),
            "state" to "expected",
            "response_type" to "code",
            "redirect_uri" to "https://example.com/callback",
            "code_challenge" to "challenge",
            "code_challenge_method" to "S256",
        ))
        val selected = requireNotNull(original.forSelectedGuild(99L, listOf(99L), Permission.ADMINISTRATOR))
        val gson = GsonBuilder().setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES).create()
        val json = gson.toJsonTree(selected.authorizationBody()).asJsonObject
        assertEquals(Permission.MANAGE_GUILD.toString(), json.get("permissions").asString)
        assertEquals(99L, json.get("guild_id").asLong)
        assertEquals(0, json.get("integration_type").asInt)
        assertTrue(json.get("authorize").asBoolean)
        assertEquals(original.copy(guildId = 99L, permissions = Permission.MANAGE_GUILD.toString()), selected)
        assertEquals(
            "0",
            original.forSelectedGuild(99L, listOf(99L), Permission.ADMINISTRATOR or Permission.MANAGE_GUILD)
                ?.authorizationBody()?.permissions,
        )
        assertEquals(original.permissions, original.forSelectedGuild(99L, listOf(99L))?.authorizationBody()?.permissions)
        assertNull(original.forSelectedGuild(99L, listOf(99L), Permission.BAN_MEMBERS))
        assertNull(original.forSelectedGuild(99L, listOf(12L), Permission.ADMINISTRATOR))
    }

    @Test
    fun sendMessagesCanBeClearedAndUnknownHighBitsAreNeverSilentlyGranted() {
        val high = 1L shl 63
        val known = setOf(Permission.SEND_MESSAGES, Permission.MANAGE_GUILD, Permission.USE_EXTERNAL_APPS)
        val raw = (Permission.SEND_MESSAGES or Permission.MANAGE_GUILD or Permission.USE_EXTERNAL_APPS or high)
            .toULong().toString()
        val request = WidgetOauth2Authorize.parse(mapOf("client_id" to "42", "scope" to "bot", "permissions" to raw))
        assertEquals(known + high, WidgetOauth2Authorize.requestedPermissionBits(raw)?.toSet())
        val excluded = requireNotNull(WidgetOauth2Authorize.excludedBotPermissionBits(raw, known, Permission.SEND_MESSAGES))
        assertEquals(Permission.SEND_MESSAGES or high, excluded)
        val submission = requireNotNull(request.forSelectedGuild(99L, listOf(99L), excluded))
        assertEquals((Permission.MANAGE_GUILD or Permission.USE_EXTERNAL_APPS).toString(), submission.authorizationBody().permissions)
        val withHighKnown = requireNotNull(WidgetOauth2Authorize.excludedBotPermissionBits(raw, known + high, high))
        assertEquals(high, withHighKnown)
        val withoutHigh = requireNotNull(request.forSelectedGuild(99L, listOf(99L), withHighKnown))
        assertEquals((Permission.SEND_MESSAGES or Permission.MANAGE_GUILD or Permission.USE_EXTERNAL_APPS).toString(),
            withoutHigh.authorizationBody().permissions)
    }

    @Test
    fun onlyNewVerifiedIntegrationsCanSubmitChangedPermissionChoices() {
        val gson = GsonBuilder().setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES).create()
        fun integration(json: String) = gson.fromJson(json, ModelGuildIntegration::class.java)
        assertTrue(WidgetOauth2Authorize.botPermissionSelectionAllowed(42L, emptyList()))
        assertTrue(WidgetOauth2Authorize.botPermissionSelectionAllowed(42L, listOf(
            integration("""{"type":"discord","application":{"id":"54"}}"""),
            integration("""{"type":"twitch","account":{"id":"42"}}"""),
        )))
        assertFalse(WidgetOauth2Authorize.botPermissionSelectionAllowed(42L, listOf(
            integration("""{"type":"discord","application":{"id":"42"}}"""),
        )))
        assertFalse(WidgetOauth2Authorize.botPermissionSelectionAllowed(42L, listOf(
            integration("""{"type":"discord"}"""),
        )))
    }

    @Test
    fun legacyInstallParamsRemainGuildOnly() {
        val legacy = ApplicationDirectoryApplication(
            id = 42,
            name = "Legacy",
            installParams = ApplicationInstallParams(listOf("applications.commands"), "8"),
        )

        assertEquals(setOf(0), legacy.supportedIntegrationTypes)
        assertEquals("8", legacy.installParams(0)?.permissions)
        assertNull(legacy.installParams(1))
    }

    @Test
    fun userOauthCanUseServerConfigurationWithoutGuildSelection() {
        val params = ApplicationInstallCoordinator.InstallRequest(
            applicationId = 42,
            scopes = null,
            permissions = null,
            integrationType = 1,
        ).authorizeParameters()

        assertEquals("1", params["integration_type"])
        assertFalse(params.containsKey("scope"))
        assertFalse(params.containsKey("permissions"))
        assertFalse(params.containsKey("guild_id"))
        assertFalse(params.containsKey("disable_guild_select"))
        val request = WidgetOauth2Authorize.parse(params)
        assertFalse(request.isUnsupported)
        assertEquals(listOf("applications.commands"), request.displayScopeNames)
        assertTrue(WidgetOauth2Authorize.parse(params + ("guild_id" to "99")).isUnsupported)
        assertTrue(WidgetOauth2Authorize.parse(params + ("scope" to "bot")).isUnsupported)
    }

    @Test
    fun guildEligibilityRequiresOwnershipOrManageGuild() {
        val owned = Guild(id = 1, name = "Owned", ownerId = 7)
        val managed = Guild(id = 2, name = "Managed", ownerId = 8)
        val denied = Guild(id = 3, name = "Denied", ownerId = 8)
        val eligible = ApplicationInstallCoordinator.eligibleGuilds(
            listOf(denied, managed, owned),
            mapOf(2L to Permission.MANAGE_GUILD, 3L to Permission.VIEW_CHANNEL),
            userId = 7,
        )

        assertEquals(listOf("Managed", "Owned"), eligible.map { it.name })
        assertTrue(ApplicationInstallCoordinator.eligibleGuilds(listOf(denied), emptyMap(), 7).isEmpty())
    }

    @Test
    fun customInstallUrlDoesNotChangeDeclaredContexts() {
        val application = app(
            mapOf(0 to config("32"), 1 to config("0")),
            customInstallUrl = "https://example.com/install",
        )

        assertTrue(ExternalUriPolicy.isAllowed(requireNotNull(application.customInstallUrl)))
        assertEquals(listOf(1, 0), ApplicationInstallCoordinator.installTargets(application))
    }

    @Test
    fun directoryUsesOnlyFirstPartyInteractiveAndFeedbackViews() {
        val coordinator = source("java/com/discord/widgets/applicationdirectory/ApplicationInstallCoordinator.kt")
        listOf("AlertDialog", "MaterialAlertDialogBuilder", "ArrayAdapter", "Spinner", "ProgressBar").forEach {
            assertFalse("install runtime must not use $it", coordinator.contains(it))
        }
        val authorize = source("java/com/discord/widgets/auth/WidgetOauth2Authorize.kt")
        assertTrue(coordinator.contains("WidgetOauth2Authorize.launch"))
        assertFalse(coordinator.contains("SelectorDialog.show"))
        assertTrue(authorize.contains("SelectorDialog.show"))
        assertTrue(coordinator.contains("WidgetNoticeDialog.Builder"))

        listOf("widget_application_directory.xml", "widget_application_directory_detail.xml").forEach { name ->
            val layout = source("res/layout/$name")
            listOf("<Spinner", "<ProgressBar", "<Button", "<EditText", "MaterialButton").forEach {
                assertFalse("$name must not contain $it", layout.contains(it))
            }
            assertTrue("$name must use first-party loading UI", layout.contains("com.discord.views.typing.TypingDots"))
            assertTrue("$name must use first-party buttons", layout.contains("com.discord.views.LoadingButton"))
        }
    }

    @Test
    fun modernOauthParamsParseAndCancellationGuardsRemainClosed() {
        val request = WidgetOauth2Authorize.parse(
            mapOf(
                "client_id" to "42",
                "scope" to "applications.commands bot",
                "permissions" to "32",
                "integration_type" to "0",
                "guild_id" to "99",
                "disable_guild_select" to "true",
            ),
        )
        assertFalse(request.isUnsupported)
        assertEquals(0, request.integrationType)
        assertEquals(99L, request.guildId)
        assertTrue(request.disableGuildSelect)
        val unselected = WidgetOauth2Authorize.parse(mapOf("client_id" to "42", "scope" to "bot"))
        assertFalse(unselected.isUnsupported)
        assertEquals(null, unselected.forSelectedGuild(null, listOf(99L)))
        assertEquals(null, unselected.forSelectedGuild(88L, listOf(99L)))
        assertEquals(99L, unselected.forSelectedGuild(99L, listOf(99L))?.guildId)
        assertEquals(null, request.forSelectedGuild(88L, listOf(88L, 99L)))
        assertEquals(99L, request.forSelectedGuild(99L, listOf(88L, 99L))?.guildId)
        assertFalse(ExternalUriPolicy.isAllowed("http://example.com/install"))
    }

    @Test
    fun nativeCustomDiscordInstallPreservesTheDeveloperGrant() {
        val url = "https://discord.com/oauth2/authorize?client_id=42&scope=bot+applications.commands" +
            "&permissions=8&guild_id=99&disable_guild_select=true&response_type=code" +
            "&redirect_uri=https%3A%2F%2Fexample.com%2Fcallback&state=state%2Bvalue&prompt=consent" +
            "&code_challenge=proof&code_challenge_method=S256"
        val params = requireNotNull(WidgetOauth2Authorize.nativeCustomInstallParameters(url, 42L))
        val request = WidgetOauth2Authorize.parse(params)
        val chosen = requireNotNull(request.forSelectedGuild(99L, listOf(99L)))
        assertEquals(listOf("bot", "applications.commands"), chosen.scopeNames)
        assertEquals("8", chosen.permissions)
        assertEquals("https://example.com/callback", chosen.redirectUrl)
        assertEquals("state+value", chosen.state)
        assertEquals("code", chosen.responseType)
        assertEquals("consent", chosen.prompt)
        assertEquals("proof", chosen.codeChallenge)
        assertEquals("S256", chosen.codeChallengeMethod)
        assertEquals("true", chosen.internalReferrer)
    }

    @Test
    fun bareAndContextOnlyDiscordLinksUseOnlyPublishedInstallSettings() {
        val app = app(mapOf(0 to ApplicationIntegrationTypeConfig(ApplicationInstallParams(listOf("bot"), "8"))))
        val bare = "https://discord.com/oauth2/authorize?client_id=42"
        val fixed = bare + "&integration_type=0&guild_id=99&disable_guild_select=true"
        assertEquals(mapOf("client_id" to "42"), ApplicationInstallCoordinator.defaultDiscordInstallQuery(app, bare))
        val parameters = ApplicationInstallCoordinator.installRequest(app, 0).authorizeParameters() +
            requireNotNull(ApplicationInstallCoordinator.defaultDiscordInstallQuery(app, fixed))
        val request = WidgetOauth2Authorize.parse(parameters)
        assertEquals(listOf("bot"), request.scopeNames)
        assertEquals("8", request.permissions)
        assertEquals(99L, request.guildId)
        assertEquals(null, ApplicationInstallCoordinator.defaultDiscordInstallQuery(app, fixed + "&state=custom"))
        assertEquals(null, ApplicationInstallCoordinator.defaultDiscordInstallQuery(
            app.copy(integrationTypesConfig = mapOf(0 to null)), fixed,
        ))
    }

    @Test
    fun customUrlsThatWouldChangeGrantOrDestinationStayExternal() {
        val path = "/oauth2/authorize?client_id=42&scope=bot"
        val url = "https://discord.com" + path
        for (custom in listOf(
            url + "&permissions=8&permissions=0",
            url + "&unknown_parameter=value",
            url + "&prompt=none",
            url + "&disable_guild_select=true",
            url + "&guild_id=invalid",
            url + "#extra",
            url.replace("scope=bot", "scope=webhook.incoming+bot"),
            "https://discord.com@other.example" + path,
            "https://other.example@discord.com" + path,
            "https://discord.com:444" + path,
            "http://discord.com" + path,
        )) assertEquals(custom, null, WidgetOauth2Authorize.nativeCustomInstallParameters(custom, 42L))
        assertEquals(null, WidgetOauth2Authorize.nativeCustomInstallParameters(url, 43L))
    }

    @Test
    fun userAndGuildInstallsCompleteDiscordLocationInApp() {
        val location = "https://discord.com/oauth2/authorized"
        val user = WidgetOauth2Authorize.parse(
            mapOf("client_id" to "42", "integration_type" to "1", "internal_referrer" to "true"),
        )
        val guild = WidgetOauth2Authorize.parse(
            mapOf(
                "client_id" to "42",
                "scope" to "applications.commands bot",
                "integration_type" to "0",
                "guild_id" to "99",
                "internal_referrer" to "true",
            ),
        )

        assertEquals(WidgetOauth2Authorize.CompletionRoute.Internal, WidgetOauth2Authorize.classifyCompletion(user, location))
        assertEquals(WidgetOauth2Authorize.CompletionRoute.Internal, WidgetOauth2Authorize.classifyCompletion(guild, location))
    }

    @Test
    fun onlyExplicitMatchingExternalOauthCallbackLeavesTheApp() {
        val request = WidgetOauth2Authorize.parse(
            mapOf(
                "client_id" to "42",
                "scope" to "identify",
                "redirect_uri" to "https://example.com/oauth/callback",
            ),
        )

        assertEquals(
            WidgetOauth2Authorize.CompletionRoute.External("https://example.com/oauth/callback?code=ok"),
            WidgetOauth2Authorize.classifyCompletion(request, "https://example.com/oauth/callback?code=ok"),
        )
        assertEquals(
            WidgetOauth2Authorize.CompletionRoute.Invalid,
            WidgetOauth2Authorize.classifyCompletion(request, "https://evil.example/oauth/callback?code=ok"),
        )
    }

    @Test
    fun malformedUnsafeAndUnexpectedInstallLocationsFailClosed() {
        val install = WidgetOauth2Authorize.parse(
            mapOf("client_id" to "42", "integration_type" to "1", "internal_referrer" to "true"),
        )
        val callback = WidgetOauth2Authorize.parse(
            mapOf("client_id" to "42", "scope" to "identify", "redirect_uri" to "https://example.com/callback"),
        )

        assertEquals(WidgetOauth2Authorize.CompletionRoute.Invalid, WidgetOauth2Authorize.classifyCompletion(install, "://bad"))
        assertEquals(WidgetOauth2Authorize.CompletionRoute.Invalid, WidgetOauth2Authorize.classifyCompletion(install, null))
        assertEquals(WidgetOauth2Authorize.CompletionRoute.Invalid, WidgetOauth2Authorize.classifyCompletion(install, "https://discord.com/oauth2/authorized?error=access_denied"))
        assertEquals(WidgetOauth2Authorize.CompletionRoute.Invalid, WidgetOauth2Authorize.classifyCompletion(install, "https://discord.com/channels/@me"))
        assertEquals(
            WidgetOauth2Authorize.CompletionRoute.Invalid,
            WidgetOauth2Authorize.classifyCompletion(callback, "javascript:alert(1)"),
        )
        assertEquals(
            WidgetOauth2Authorize.CompletionRoute.Invalid,
            WidgetOauth2Authorize.classifyCompletion(install, "https://example.com/callback"),
        )
    }

    @Test
    fun cancellationIsTypedAndInternalSuccessHasNoBrowserBranch() {
        assertEquals(
            WidgetOauth2Authorize.CompletionResult.CANCELLED,
            WidgetOauth2Authorize.completionResult(null),
        )
        val oauth = source("java/com/discord/widgets/auth/WidgetOauth2Authorize.kt")
        assertTrue(oauth.contains("CompletionRoute.Internal -> complete(CompletionResult.SUCCESS)"))
        assertFalse(oauth.contains("CompletionRoute.Internal -> UriHandler"))
    }

    @Test
    fun onlyDiscordApplicationDirectoryRoutesAreAccepted() {
        val index = DeepLinkParser.parse("https://discord.com/discovery/applications/search?q=music")
        val detail = DeepLinkParser.parse("https://discord.com/discovery/applications/42")
        val foreign = DeepLinkParser.parse("https://example.com/discovery/applications/42")

        assertEquals(DeepLinkRoute.ApplicationDirectory(), (index as LinkParseResult.Internal).route)
        assertEquals(DeepLinkRoute.ApplicationDirectory(42), (detail as LinkParseResult.Internal).route)
        assertTrue(foreign is LinkParseResult.External)
    }

    @Test
    fun discordOauthCallbackIsConsumedAsInternalNavigation() {
        val web = DeepLinkParser.parse("https://discord.com/oauth2/authorized?code=redacted")
        val app = DeepLinkParser.parse("axycord://action/oauth2/callback?code=redacted")

        assertTrue((web as LinkParseResult.Internal).route is DeepLinkRoute.OAuthCallback)
        assertTrue((app as LinkParseResult.Internal).route is DeepLinkRoute.OAuthCallback)
    }

    private fun app(
        configs: Map<Int, ApplicationIntegrationTypeConfig>,
        customInstallUrl: String? = null,
    ) = ApplicationDirectoryApplication(
        id = 42,
        name = "App",
        integrationTypesConfig = configs,
        customInstallUrl = customInstallUrl,
    )

    private fun config(permissions: String) = ApplicationIntegrationTypeConfig(
        ApplicationInstallParams(listOf("applications.commands"), permissions),
    )

    private fun source(path: String) = File(root, "app/src/main/$path").readText()
}
