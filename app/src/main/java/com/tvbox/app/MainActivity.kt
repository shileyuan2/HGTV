package com.tvbox.app

import android.os.Bundle
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tvbox.app.data.DefaultDoubanHotRepository
import com.tvbox.app.data.DefaultMovieRepository
import com.tvbox.app.data.SharedAppSettingsRepository
import com.tvbox.app.data.SharedDoubanHotCache
import com.tvbox.app.data.SharedHistoryRepository
import com.tvbox.app.data.SharedPlaybackHealthRepository
import com.tvbox.app.data.videoSourceCatalogRepository
import com.tvbox.app.ui.TvBoxApp
import com.tvbox.app.ui.TvBoxViewModel
import com.tvbox.app.ui.TvScreen
import com.tvbox.app.ui.theme.TVBoxTheme

class MainActivity : ComponentActivity() {

    /** 首页连按两次返回才退出，第一次只提示。 */
    private var lastBackPressedAt = 0L

    private val viewModel: TvBoxViewModel by viewModels {
        TvBoxViewModelFactory(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val state = viewModel.state.collectAsStateWithLifecycle().value
            TVBoxTheme(
                theme = state.appSettings.theme,
                fontScale = state.appSettings.fontScale,
            ) {
                BackHandler {
                    if (state.screen != TvScreen.Home) {
                        viewModel.goBack()
                    } else {
                        val now = System.currentTimeMillis()
                        if (now - lastBackPressedAt < 2000L) {
                            finish()
                        } else {
                            lastBackPressedAt = now
                            Toast.makeText(
                                this@MainActivity,
                                "再按一次返回退出 HGTV",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                }
                TvBoxApp(
                    state = state,
                    actions = viewModel,
                )
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        return super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        super.onResume()
        viewModel.syncVideoSources()
    }
}

private class TvBoxViewModelFactory(
    private val activity: ComponentActivity,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return TvBoxViewModel(
            repository = DefaultMovieRepository(),
            doubanHotRepository = DefaultDoubanHotRepository(
                cache = SharedDoubanHotCache(activity.applicationContext),
            ),
            videoSourceCatalogRepository = videoSourceCatalogRepository(activity.applicationContext),
            appSettingsRepository = SharedAppSettingsRepository(activity.applicationContext),
            playbackHealthRepository = SharedPlaybackHealthRepository(activity.applicationContext),
            historyRepository = SharedHistoryRepository(activity.applicationContext),
        ) as T
    }
}
