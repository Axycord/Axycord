package com.discord.app

import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.content.pm.PackageManager
import androidx.fragment.app.FragmentActivity
import com.discord.utilities.ShareUtils
import com.discord.utilities.intent.AppIntentContract
import com.discord.utilities.intent.AppIntentParser
import com.discord.widgets.share.WidgetIncomingShare

class AppActionActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (AppIntentParser.parse(intent)) {
            is AppIntentContract.Share -> {
                if (savedInstanceState == null) {
                    ShareUtils.getSharedContent(intent)
                        ?.takeIf { shared -> shared.uris.all { uri ->
                            val authority = uri.authority
                            authority != null &&
                                !authority.startsWith("$packageName.") && authority != packageName &&
                                packageManager.resolveContentProvider(authority, 0)?.packageName != packageName &&
                                checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION) ==
                                PackageManager.PERMISSION_GRANTED
                        } }
                        ?.let { WidgetIncomingShare.launch(this, it) }
                }
                finish()
            }
            is AppIntentContract.SdkAction -> startActivity(
                Intent(intent)
                    .setClass(this, AppActivity.Main::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            ).also { finish() }
            else -> finish()
        }
    }
}
