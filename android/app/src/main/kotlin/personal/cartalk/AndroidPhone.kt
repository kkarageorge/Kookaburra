package personal.cartalk

import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import android.provider.Settings
import personal.cartalk.core.ClaudeScreen
import personal.cartalk.core.MusePhone
import personal.cartalk.core.MuseScreen
import personal.cartalk.core.Opening
import personal.cartalk.core.Phone
import personal.cartalk.core.Project
import personal.cartalk.core.UiNode

/** The phone, with Claude's and Muse's screens reached through [HelperService]. */
class AndroidPhone(private val context: Context) : Phone, MusePhone {
    private val helper get() = HelperService.instance

    override val claudeInstalled get() = versionOf(CLAUDE) != null
    override val museInstalled get() = versionOf(MUSE) != null

    override val claudeIsAssistant: Boolean
        get() = try {
            Settings.Secure.getString(context.contentResolver, "assistant")
                ?.let(ComponentName::unflattenFromString)?.packageName == CLAUDE
        } catch (_: RuntimeException) {
            false
        }

    override val helperOn get() = helper != null
    override val locked get() = context.getSystemService(KeyguardManager::class.java).isDeviceLocked
    override val screenOn get() = context.getSystemService(PowerManager::class.java).isInteractive

    override fun claudeScreen() = helper?.claudeScreen() ?: ClaudeScreen()
    override fun museScreen() = helper?.museScreen() ?: MuseScreen()
    override fun press(node: UiNode) = helper?.press(node) ?: false
    override fun touch(node: UiNode) = helper?.touch(node) ?: false
    override fun type(node: UiNode, text: String) = helper?.type(node, text) ?: false

    override fun goBack() {
        helper?.goBack()
    }

    override fun open(how: Opening, project: Project?): Boolean {
        val helper = helper ?: return false
        return try {
            // Only the helper may open a screen while this app is in the background.
            helper.startActivity(
                Intent(context, HandOffActivity::class.java)
                    .setAction(how.name)
                    .putExtra(HandOffActivity.LINK, project?.link)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
            )
            true
        } catch (e: RuntimeException) {
            Report.add("Open failed: $e")
            false
        }
    }

    override fun openMuse(fresh: Boolean) = open(if (fresh) Opening.MUSE else Opening.MUSE_AGAIN, null)

    override fun keepAwake(on: Boolean) {
        helper?.keepAwake(on)
    }

    /** An app's version, or null if it isn't installed. */
    fun versionOf(app: String): String? = try {
        context.packageManager.getPackageInfo(app, 0).versionName ?: "?"
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    companion object {
        const val CLAUDE = "com.anthropic.claude"
        const val MUSE = "com.facebook.aura"
        const val ANDROID_AUTO = "com.google.android.projection.gearhead"
    }
}
