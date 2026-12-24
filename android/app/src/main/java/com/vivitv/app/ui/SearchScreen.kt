package com.vivitv.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vivitv.app.ViviUiState
import com.vivitv.app.ui.theme.ViviColors
import com.vivitv.core.MediaItem

@Composable
fun SearchScreen(
    uiState: ViviUiState,
    contentFocusRequester: FocusRequester,
    railFocusRequester: FocusRequester,
    onQueryChange: (String) -> Unit,
    onPlayItem: (List<MediaItem>, Int) -> Unit,
    onAddToPlaylist: (MediaItem) -> Unit
) {
    val rows = remember(uiState.searchResults) { uiState.searchResults.chunked(3) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Search", color = ViviColors.TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = uiState.searchQuery,
                        onValueChange = onQueryChange,
                        placeholder = { Text("Search movies, shows, music, or filenames…", color = ViviColors.TextMuted) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onQueryChange(uiState.searchQuery) }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = ViviColors.Orange,
                            unfocusedBorderColor = ViviColors.BorderSubtle,
                            focusedContainerColor = ViviColors.CardSurface,
                            unfocusedContainerColor = ViviColors.CardSurface,
                            cursorColor = ViviColors.Orange
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(contentFocusRequester)
                            .focusProperties { left = railFocusRequester }
                    )
                    if (uiState.searchQuery.isNotEmpty()) {
                        TvActionButton(label = "✕ Clear", onClick = { onQueryChange("") })
                    }
                }
            }
        }

        if (uiState.searchQuery.isBlank()) {
            item {
                Text(
                    "Type any part of a title or filename to search across your entire library. Hold OK on any result to add to a playlist.",
                    color = ViviColors.TextSecondary,
                    fontSize = 14.sp
                )
            }
        } else if (uiState.searchResults.isEmpty()) {
            item {
                Text(
                    "No matches for \"${uiState.searchQuery}\".",
                    color = ViviColors.TextSecondary,
                    fontSize = 15.sp
                )
            }
        } else {
            item {
                Text(
                    "RESULTS (${uiState.searchResults.size})",
                    color = ViviColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp
                )
            }
            itemsIndexed(
                items = rows,
                key = { _, rowItems -> "sr_${rowItems.first().id}" }
            ) { rowIdx, rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    rowItems.forEachIndexed { colIdx, item ->
                        val flatIndex = rowIdx * 3 + colIdx
                        MediaCard(
                            item = item,
                            modifier = Modifier
                                .weight(1f)
                                .then(if (colIdx == 0) Modifier.focusProperties { left = railFocusRequester } else Modifier),
                            onPlay = { onPlayItem(uiState.searchResults, flatIndex) },
                            onAddToPlaylist = { onAddToPlaylist(item) }
                        )
                    }
                    repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
