package com.mownload.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.fragment.app.FragmentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.mownload.app.ui.MainScreen
import com.mownload.app.ui.MainViewModel
import com.mownload.app.ui.MownloadTheme

// FragmentActivity (a ComponentActivity) is needed for the fingerprint / PIN prompt of the vault
class MainActivity : FragmentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()   // status/navigation bars follow the light or dark theme
        super.onCreate(savedInstanceState)
        handleShare(intent)
        setContent { MownloadTheme { MainScreen(vm) } }
    }

    /** The vault and the kids-mode Settings lock again whenever Mownload goes to the background (fixes #5 #9). */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) { Vault.setUnlocked(false); KidsMode.relock() }
        // changes are saved in batches; write anything pending now, in case Android closes the app
        Thread {
            DownloadManager.flush(); History.flush(); com.mownload.app.diag.EventLog.flush()
        }.start()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    /** A link shared from YouTube / Chrome / Instagram... -> put it in the box and search right away. */
    private fun handleShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val link = Regex("https?://\\S+").find(text)?.value ?: return
        vm.url = link
        vm.tab = 1   // shared links open straight in the Download tab
        vm.search(fromOtherApp = true)   // security fix #7: links from other apps can't point into your home network
    }
}
