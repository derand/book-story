/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

@file:Suppress("UnusedVariable", "unused")

package ua.acclorite.book_story.presentation.main

import android.annotation.SuppressLint
import android.content.Intent
import android.database.CursorWindow
import android.os.Bundle
import android.view.ActionMode
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.togetherWith
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.collections.immutable.persistentListOf
import ua.acclorite.book_story.R
import ua.acclorite.book_story.core.log.logE
import ua.acclorite.book_story.core.log.messageForLog
import ua.acclorite.book_story.data.model.file.CachedFile
import ua.acclorite.book_story.data.settings.SettingsManager
import ua.acclorite.book_story.presentation.browse.BrowseModel
import ua.acclorite.book_story.presentation.browse.BrowseScreen
import ua.acclorite.book_story.presentation.history.HistoryModel
import ua.acclorite.book_story.presentation.history.HistoryScreen
import ua.acclorite.book_story.presentation.library.LibraryModel
import ua.acclorite.book_story.presentation.library.LibraryScreen
import ua.acclorite.book_story.presentation.navigator.NavigatorItem
import ua.acclorite.book_story.presentation.navigator.StackEvent
import ua.acclorite.book_story.presentation.settings.CategoriesModel
import ua.acclorite.book_story.presentation.settings.ColorPresetsModel
import ua.acclorite.book_story.presentation.start.StartScreen
import ua.acclorite.book_story.ui.common.components.navigation_bar.NavigationBar
import ua.acclorite.book_story.ui.common.components.navigation_rail.NavigationRail
import ua.acclorite.book_story.ui.common.helpers.ProvideSettings
import ua.acclorite.book_story.ui.common.helpers.isDark
import ua.acclorite.book_story.ui.common.helpers.value
import ua.acclorite.book_story.ui.main.MainActivityKeyboardManager
import ua.acclorite.book_story.ui.main.MainFileOpenEffects
import ua.acclorite.book_story.ui.main.TextActionMode
import ua.acclorite.book_story.ui.main.VolumeKeyPaging
import ua.acclorite.book_story.ui.navigator.Navigator
import ua.acclorite.book_story.ui.navigator.NavigatorTabs
import ua.acclorite.book_story.ui.settings.ColorPresetsEffects
import ua.acclorite.book_story.ui.theme.BookStoryTheme
import ua.acclorite.book_story.ui.theme.Transitions
import java.lang.reflect.Field
import javax.inject.Inject


@SuppressLint("DiscouragedPrivateApi")
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject
    lateinit var settings: SettingsManager
    private val colorPresetsModel: ColorPresetsModel by viewModels()
    private val categoriesModel: CategoriesModel by viewModels()
    private val mainModel: MainModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition {
            !settings.initialized.value ||
                    !colorPresetsModel.initialized.value ||
                    !categoriesModel.initialized.value
        }

        super.onCreate(savedInstanceState)

        // Bigger Cursor size for Room
        try {
            val field: Field = CursorWindow::class.java.getDeclaredField("sCursorWindowSize")
            field.isAccessible = true
            field.set(null, 100 * 1024 * 1024)
        } catch (e: Exception) {
            logE("MainActivity", "Could not enlarge the cursor window: ${e.messageForLog()}")
        }

        // Edge to edge
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)

        // Only on a fresh launch. The activity keeps the intent that started it,
        // so every recreation would otherwise open the same file again — and
        // after the process was killed that re-open fails anyway, since the
        // grant died with the task, turning a file that opened fine into an
        // error the user did nothing to cause.
        if (savedInstanceState == null) receiveFile(intent)

        setContent {
            // Initializing Screen Models
            val libraryModel = hiltViewModel<LibraryModel>()
            val historyModel = hiltViewModel<HistoryModel>()
            val browseModel = hiltViewModel<BrowseModel>()

            ProvideSettings(settings) {
                ColorPresetsEffects(
                    effects = colorPresetsModel.effects,
                    state = colorPresetsModel.state
                )

                val tabs = persistentListOf(
                    NavigatorItem(
                        screen = LibraryScreen,
                        title = R.string.library_screen,
                        tooltip = R.string.library_content_desc,
                        selectedIcon = R.drawable.library_screen_filled,
                        unselectedIcon = R.drawable.library_screen_outlined
                    ),
                    NavigatorItem(
                        screen = HistoryScreen,
                        title = R.string.history_screen,
                        tooltip = R.string.history_content_desc,
                        selectedIcon = R.drawable.history_screen_filled,
                        unselectedIcon = R.drawable.history_screen_outlined
                    ),
                    NavigatorItem(
                        screen = BrowseScreen,
                        title = R.string.browse_screen,
                        tooltip = R.string.browse_content_desc,
                        selectedIcon = R.drawable.browse_screen_filled,
                        unselectedIcon = R.drawable.browse_screen_outlined
                    )
                )

                MainActivityKeyboardManager()

                if (settings.initialized.collectAsStateWithLifecycle().value) {
                    val isDark = settings.darkTheme.value.isDark()

                    BookStoryTheme(
                        theme = settings.theme.value,
                        isDark = isDark,
                        pureDark = settings.pureDark.value,
                        themeContrast = settings.themeContrast.value
                    ) {
                        Navigator(
                            initialScreen = if (settings.showStartScreen.value) StartScreen
                            else LibraryScreen,
                            transitionSpec = { lastEvent ->
                                when (lastEvent) {
                                    StackEvent.DEFAULT -> {
                                        Transitions.SlidingTransitionIn
                                            .togetherWith(Transitions.SlidingTransitionOut)
                                    }

                                    StackEvent.POP -> {
                                        Transitions.BackSlidingTransitionIn
                                            .togetherWith(Transitions.BackSlidingTransitionOut)
                                    }
                                }
                            },
                            contentKey = {
                                when (it) {
                                    LibraryScreen, HistoryScreen, BrowseScreen -> "tabs"
                                    else -> it
                                }
                            },
                            backHandlerEnabled = { it != StartScreen },
                            // Over the screens rather than inside one: opening a
                            // book replaces the reader, and anything living in a
                            // screen's own content is disposed as that screen
                            // goes — cancelling the very job doing the replacing.
                            overlay = { MainFileOpenEffects(mainModel = mainModel) }
                        ) { screen ->
                            when (screen) {
                                LibraryScreen, HistoryScreen, BrowseScreen -> {
                                    NavigatorTabs(
                                        currentTab = screen,
                                        transitionSpec = {
                                            Transitions.FadeTransitionIn
                                                .togetherWith(Transitions.FadeTransitionOut)
                                        },
                                        navigationBar = {
                                            NavigationBar(
                                                tabs = tabs,
                                                showLabels = settings.showNavigationLabels.value
                                            )
                                        },
                                        navigationRail = {
                                            NavigationRail(
                                                tabs = tabs,
                                                showLabels = settings.showNavigationLabels.value
                                            )
                                        }
                                    ) { tab ->
                                        tab.Content()
                                    }
                                }

                                else -> {
                                    screen.Content()
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * A book tapped in a file manager. The activity is `singleTask`, so a file
     * arriving while the app runs reaches the one instance through
     * [onNewIntent]; the first one arrives as the intent that started it.
     *
     * The read permission carried by the intent is transient — it lasts as long
     * as the task holding it and cannot be persisted, because a file manager
     * does not offer it as persistable. That is what makes this a preview rather
     * than an import.
     */
    private fun receiveFile(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val uri = intent.data ?: return
        mainModel.onFileReceived(uri.toString())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receiveFile(intent)
    }

    // Volume keys turn pages while the reader asks for them, and it asks here
    // rather than through a modifier because a key event reaching the view
    // hierarchy has already passed the window that handles the volume; see
    // [VolumeKeyPaging]. Nothing else in the app takes a hardware key, so the
    // question is only ever asked of one listener.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (VolumeKeyPaging.intercept(event)) return true
        return super.dispatchKeyEvent(event)
    }

    // The text-selection toolbar is an action mode on the window, whoever put it
    // there — the app's own or the platform's. The reader reads it to know that a
    // tap belongs to the selection; see [TextActionMode].
    override fun onActionModeStarted(mode: ActionMode?) {
        TextActionMode.active = true
        super.onActionModeStarted(mode)
    }

    override fun onActionModeFinished(mode: ActionMode?) {
        TextActionMode.active = false
        super.onActionModeFinished(mode)
    }

    override fun onDestroy() {
        // Only the copies made to hand books to parsers that need a real path, not
        // the whole cache: the parse cache and the reader's image files live there
        // too, and they are meant to survive a book being closed. And only when
        // the app is really being left: a recreation (a system font size change,
        // a keyboard plugged in) also ends here, while a book is open or opening
        // and still reading its copy.
        if (isFinishing && !isChangingConfigurations) CachedFile.clearCopies(this)
        super.onDestroy()
    }
}