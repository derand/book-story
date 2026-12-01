/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.ui.history

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import ua.acclorite.book_story.presentation.history.HistoryEvent
import ua.acclorite.book_story.presentation.history.HistoryState
import ua.acclorite.book_story.ui.common.components.common.ListRefreshIndicator
import ua.acclorite.book_story.ui.common.helpers.LocalSettings
import ua.acclorite.book_story.ui.common.helpers.value

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScaffold(
    state: HistoryState,
    refreshState: PullToRefreshState,
    listState: LazyListState,
    canScrollBackward: Boolean,
    focusRequester: FocusRequester,
    onEvent: (HistoryEvent) -> Unit
) {
    Scaffold(
        Modifier
            .fillMaxSize()
            .pullToRefresh(
                isRefreshing = state.isRefreshing,
                state = refreshState,
                onRefresh = {
                    onEvent(HistoryEvent.OnRefreshList(loading = false, hideSearch = true))
                }
            ),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            HistoryTopBar(
                canScrollBackward = canScrollBackward,
                state = state,
                focusRequester = focusRequester,
                onEvent = onEvent
            )
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = paddingValues.calculateTopPadding())
        ) {
            // History is read from the statistics, so with collection off it
            // would quietly stop growing; say so instead, with the way there.
            if (!LocalSettings.current.collectStatistics.value) {
                HistoryStatisticsOffPlaceholder(onEvent = onEvent)
            } else {
                HistoryLayout(
                    statistics = state.statistics,
                    onEvent = onEvent,
                    listState = listState,
                    history = state.history,
                    isLoading = state.isLoading,
                    isRefreshing = state.isRefreshing,
                )

                HistoryEmptyPlaceholder(
                    isLoading = state.isLoading,
                    isRefreshing = state.isRefreshing,
                    isHistoryEmpty = state.history.isEmpty(),
                    loadFailed = state.loadFailed,
                    onEvent = onEvent
                )
            }

            ListRefreshIndicator(state = refreshState, isRefreshing = state.isRefreshing)
        }
    }
}