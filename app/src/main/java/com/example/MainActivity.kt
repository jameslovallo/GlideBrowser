package com.example

import android.app.PictureInPictureParams
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.adblock.AdBlocker
import com.example.data.FavoritesRepository
import com.example.data.GlideDatabase
import com.example.data.OpenTabsRepository
import com.example.data.SiteSettingsStore
import com.example.ui.browser.BrowserScreen
import com.example.ui.browser.BrowserViewModel
import com.example.ui.browser.DockedVideo
import com.example.ui.theme.GlideTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val viewModel: BrowserViewModel by viewModels {
        val db = GlideDatabase.getInstance(applicationContext)
        BrowserViewModel.Factory(
            favoritesRepository = FavoritesRepository(db.favoriteDao()),
            openTabsRepository = OpenTabsRepository(db.openTabDao()),
            siteSettingsStore = SiteSettingsStore(applicationContext),
            adBlocker = AdBlocker.getInstance(applicationContext),
            appContext = applicationContext,
        )
    }

    private val isInPipMode = MutableStateFlow(false)
    private var lastVideoBounds: Rect? = null

    private val supportsPip: Boolean
        get() =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        handleIncomingIntent(intent)
        AdBlocker.getInstance(applicationContext).start()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                viewModel.uiState
                    .map { it.dockedVideo }
                    .distinctUntilChanged()
                    .collect { video ->
                        if (supportsPip && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            updatePipParams(video)
                        }
                    }
            }
        }

        setContent {
            val pipActive by isInPipMode.collectAsStateWithLifecycle()
            GlideTheme {
                BrowserScreen(
                    viewModel = viewModel,
                    isInPictureInPicture = pipActive,
                    onVideoBoundsChanged = { rect ->
                        lastVideoBounds = rect
                        if (supportsPip && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            updatePipParams(viewModel.uiState.value.dockedVideo)
                        }
                    },
                    onCastVideo = ::openSystemCastPicker,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (
            supportsPip &&
                Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S
        ) {
            val video = viewModel.uiState.value.dockedVideo
            if (video != null) {
                try {
                    enterPictureInPictureMode(buildPipParams(video))
                } catch (_: IllegalStateException) {
                    // Activity may not currently be in a state that allows PiP transition.
                }
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode.value = isInPictureInPictureMode
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun updatePipParams(video: DockedVideo?) {
        try {
            setPictureInPictureParams(buildPipParams(video))
        } catch (_: Exception) {
            // Ignore transient window state exceptions while transitioning.
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun buildPipParams(video: DockedVideo?): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
        if (video != null) {
            val safeRatio = video.safePipAspectRatio
            val numerator = (safeRatio * 1000f).roundToInt().coerceIn(420, 2390)
            builder.setAspectRatio(Rational(numerator, 1000))
            lastVideoBounds?.let { bounds ->
                if (!bounds.isEmpty) {
                    builder.setSourceRectHint(bounds)
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(video != null)
        }
        return builder.build()
    }

    private fun openSystemCastPicker() {
        try {
            startActivity(Intent(Settings.ACTION_CAST_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            viewModel.showCastUnavailableMessage()
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            val url = intent.dataString ?: return
            viewModel.handleIncomingUrl(url)
        }
    }
}
