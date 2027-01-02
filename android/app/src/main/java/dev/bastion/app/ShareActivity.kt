package dev.bastion.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import dev.bastion.app.data.SharedInbox
import dev.bastion.app.domain.MAX_SHARED_PICTURE
import dev.bastion.app.domain.sharedFile
import dev.bastion.app.domain.works.MAX_FILE_BYTES
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val ACTION_SHARED = "dev.bastion.app.SHARED"

/**
 * "Share to Bastion". Takes a private copy while the sending app still allows it, then
 * opens the app, which asks what the file is. The file is only ever data.
 */
@AndroidEntryPoint
class ShareActivity : ComponentActivity() {
    @Inject lateinit var inbox: SharedInbox

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = if (intent.action == Intent.ACTION_SEND) stream(intent) else null
        lifecycleScope.launch {
            if (uri != null && withContext(Dispatchers.IO) { take(uri) }) {
                startActivity(
                    Intent(this@ShareActivity, MainActivity::class.java)
                        .setAction(ACTION_SHARED)
                        .addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP,
                        ),
                )
            } else {
                Toast.makeText(applicationContext, R.string.share_refused, Toast.LENGTH_LONG).show()
            }
            finish()
        }
    }

    @Suppress("DEPRECATION")
    private fun stream(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }

    private fun take(uri: Uri): Boolean {
        // A file: address, or one of our own, would make the app read its private files
        // on behalf of whoever sent it.
        val authority = uri.authority.orEmpty().substringAfter('@')
        if (uri.scheme != "content" || authority.startsWith(packageName)) return false
        return try {
            val name = contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
                .orEmpty()
            val data = contentResolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(64 * 1024)
                while (out.size() <= MAX_SHARED_PICTURE) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    out.write(buffer, 0, count)
                }
                out.toByteArray()
            } ?: return false
            val file = sharedFile(name, data, MAX_FILE_BYTES) ?: return false
            inbox.put(file)
            true
        } catch (e: IOException) {
            false
        } catch (e: RuntimeException) {
            false // Another app's provider may fail in any way.
        }
    }
}
