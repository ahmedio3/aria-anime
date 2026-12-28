package com.aria.stream.ui.components.player

import com.aria.stream.ui.components.AriaMenu
import com.aria.stream.ui.components.AriaMenuRow

import com.aria.stream.ui.components.touchTargetAtLeast

import com.aria.stream.ui.components.pressable

import com.aria.stream.ui.components.PressTier

import com.aria.stream.ui.components.rememberAriaHaptics

import com.aria.stream.ui.components.AriaHaptic

import com.aria.stream.ui.components.AriaChip

import com.aria.stream.ui.components.AriaIcons
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.aria.stream.utils.itemsByKey
import com.aria.stream.ui.components.episode.EpisodeBadges
import com.aria.stream.ui.components.episode.EpisodeIndicators
import com.aria.stream.ui.components.episode.fillerKindAt
import com.aria.stream.ui.components.episode.EpisodeLoadingRow
import com.aria.stream.ui.components.episode.rememberEpisodeWindowScroll
import com.aria.stream.ui.components.episode.EpisodeEarlierRow
import com.aria.stream.ui.components.episode.EPISODE_EARLIER_KEY
import com.aria.stream.ui.components.AriaTextButton
import com.aria.stream.ui.components.pressClickable

data class PlayerEpisodeItem(
    val id: String,
    val season: Int,
    val episode: Int,
    val title: String,
    val overview: String = "",
    val stillPath: String? = null,
    val localFilePath: String = "",
    val streamUrl: String = "",
    val isDownloaded: Boolean = false,
    /** The extension episode's own data, for fetching its links. */
    val extensionData: String = ""
)

@Composable
fun PortraitPlayerBottomContent(
    activeId: String,
    activeTitle: String,
    isTv: Boolean,
    currentSeason: Int,
    currentEpisode: Int,
    isStream: Boolean,
    streamResolution: String,
    episodes: List<PlayerEpisodeItem>,
    /** Filler flags by absolute episode number, and how many episodes came before this season. */
    fillerByAbsolute: Map<Int, String> = emptyMap(),
    episodesBeforeSeason: Int = 0,
    /** Index of the opened episode inside [episodes], or -1 when it sits outside the loaded window. */
    currentEpisodeIndex: Int = -1,
    hasEarlierEpisodes: Boolean = false,
    hasLaterEpisodes: Boolean = false,
    remainingLaterEpisodes: Int = 0,
    onLoadEarlierEpisodes: () -> Unit = {},
    onLoadLaterEpisodes: () -> Unit = {},
    selectedSeason: Int,
    /** Every season of the show; empty derives them from [episodes]. */
    availableSeasons: List<Int> = emptyList(),
    /** The episode list is still loading. */
    episodesLoading: Boolean = false,
    /** Why the episode list failed, shown with a retry instead of loading forever. */
    episodesError: String? = null,
    onRetryEpisodes: () -> Unit = {},
    onSelectSeason: (Int) -> Unit,
    onSelectEpisode: (PlayerEpisodeItem) -> Unit,
    // Quality selection
    availableQualities: List<Int> = emptyList(),
    selectedQuality: Int? = null,
    /** Every stream the source returned, in display order, one entry each. */
    qualityLabels: List<String> = emptyList(),
    selectedQualityIndex: Int? = null,
    onSelectQualityIndex: (Int) -> Unit = {},
    onSelectQuality: ((Int) -> Unit)? = null,
    // Action callbacks
    playbackSpeed: Float,
    onCycleSpeed: () -> Unit,
    /** Static label of the source in use: the extension's name. */
    sourceLabel: String = "",
    /**
     * Manual source choices for a MAL work (installed anime
     * extensions only). Empty keeps the slot a static tag, which is
     * what a direct extension work gets.
     */
    sourceOptions: List<String> = emptyList(),
    selectedSourceIndex: Int? = null,
    onSelectSourceIndex: ((Int) -> Unit)? = null,
    /** A manual source switch is resolving; the slot says so. */
    sourceSwitching: Boolean = false,
    onDownloadClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val haptics = rememberAriaHaptics()

    val episodesListState = rememberLazyListState()
    var loadingNextPage by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // Auto-scroll to currently playing episode
    val seasonOptions = remember(availableSeasons, episodes) {
        availableSeasons.ifEmpty {
            episodes.map { it.season }.distinct().sorted()
        }
    }
    val seasonEpisodes = remember(episodes, selectedSeason) {
        episodes.filter { it.season == selectedSeason }.sortedBy { it.episode }
    }

    val earlierRows = if (hasEarlierEpisodes) 1 else 0
    val episodeIds = remember(seasonEpisodes) { seasonEpisodes.map { it.id } }

    // The window already opens on the batch that holds the watched episode, so this
    // is a short hop. It must not re-run when a batch is added, or the list would
    // jump back to the watched episode while he reads older ones.
    LaunchedEffect(activeId, selectedSeason, currentEpisodeIndex >= 0) {
        if (currentEpisodeIndex >= 0) {
            delay(120)
            episodesListState.animateScrollToItem(currentEpisodeIndex + earlierRows)
        }
    }

    val requestEarlierEpisodes = rememberEpisodeWindowScroll(
        state = episodesListState,
        ids = episodeIds,
        hasEarlier = hasEarlierEpisodes,
        hasLater = hasLaterEpisodes,
        topRows = earlierRows,
        onLoadEarlier = onLoadEarlierEpisodes,
        onLoadLater = {
            // The next page is composed in one frame, which read as a freeze.
            // Give the skeleton row below a frame to paint first, so the pause
            // looks like loading instead of a hang.
            if (!loadingNextPage) {
                loadingNextPage = true
                scope.launch {
                    delay(60)
                    onLoadLaterEpisodes()
                    delay(16)
                    loadingNextPage = false
                }
            }
        }
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // 1. HEADER: Title & Status Chips
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            // The chip under the name carries season and episode;
            // the name itself stays clean of the repeated suffix.
            Text(
                text = if (isTv) {
                    activeTitle.substringBefore(" - ")
                } else {
                    activeTitle
                },
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isTv) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = "الموسم $currentSeason • الحلقة $currentEpisode",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = if (isStream) Icons.Default.Cloud else Icons.Default.PhoneAndroid,
                        contentDescription = if (isStream) "بث مباشر" else "ملف محلي",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    if (isStream && streamResolution.isNotEmpty()) {
                        Text(
                            text = streamResolution,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

            }
        }

        // 2. ACTION ROW (iOS-style pill buttons: Quality Dropdown, Speed, Download)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Quality Dropdown Menu Pill. Extension links often carry
            // no numeric resolution (0) but do carry labels, so either
            // list alone is enough to offer switching in portrait.
            var qualityMenuExpanded by remember { mutableStateOf(false) }
            val canSwitchQuality = isStream &&
                (qualityLabels.isNotEmpty() || availableQualities.isNotEmpty())

            Box(modifier = Modifier.weight(1f)) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                        .clip(CircleShape)
                        .touchTargetAtLeast(44.dp)
                        .then(
                            if (canSwitchQuality) {
                                Modifier.pressable(tier = PressTier.Medium, onClick = {
                                    haptics(AriaHaptic.MenuOpen)
                                    qualityMenuExpanded = true
                                })
                            } else {
                                Modifier
                            }
                        )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.HighQuality,
                            contentDescription = null,
                            tint = if (canSwitchQuality) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            // The small button shows the quality only,
                            // extracted from the full link name; the
                            // menu keeps the whole name.
                            text = if (selectedQualityIndex != null &&
                                qualityLabels.getOrNull(selectedQualityIndex) != null
                            ) com.aria.stream.utils.QualityLabels.compactLabel(
                                qualityLabels[selectedQualityIndex]!!,
                                selectedQuality ?: 0
                            )
                            else if (selectedQuality != null && selectedQuality > 0) "${selectedQuality}p"
                            else if (isStream) streamResolution
                                .takeIf { it.isNotEmpty() && it != "0p" } ?: "الجودة"
                            else "محلي",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (canSwitchQuality) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        if (canSwitchQuality) {
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                if (canSwitchQuality) {
                    AriaMenu(
                        expanded = qualityMenuExpanded,
                        onDismiss = { qualityMenuExpanded = false }
                        ) {
                        if (qualityLabels.isNotEmpty()) {
                            qualityLabels.forEachIndexed { index, label ->
                                AriaMenuRow(
                                    label = label,
                                    selected = index == selectedQualityIndex,
                                    trailing = {
                                        if (index == selectedQualityIndex) {
                                            Icon(
                                                imageVector = AriaIcons.Checkmark,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    },
                                    onClick = {
                                        haptics(AriaHaptic.QualitySelect)
                                        qualityMenuExpanded = false
                                        onSelectQualityIndex(index)
                                    }
                                )
                            }
                        }
                        if (qualityLabels.isEmpty()) availableQualities
                            .filter { it > 0 }.forEach { q ->
                            AriaMenuRow(
                                label = "${q}p",
                                selected = q == selectedQuality,
                                trailing = {
                                    if (q == selectedQuality) {
                                        Icon(
                                            imageVector = AriaIcons.Checkmark,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                },
                                onClick = {
                                    haptics(AriaHaptic.QualitySelect)
                                    qualityMenuExpanded = false
                                    onSelectQuality?.invoke(q)
                                }
                            )
                        }
                    }
                }
            }

            // Source slot. A MAL work offers its installed anime
            // extensions here for an explicit manual switch; a
            // direct extension work keeps a static tag naming where
            // the stream came from, because there is no source
            // choice to make for it.
            if (isStream) {
                var sourceMenuExpanded by remember { mutableStateOf(false) }
                val sourceChoice = sourceOptions.isNotEmpty() &&
                    onSelectSourceIndex != null
                Box(modifier = Modifier.weight(1f)) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(38.dp)
                            .clip(CircleShape)
                            .touchTargetAtLeast(44.dp)
                            .then(
                                if (sourceChoice && !sourceSwitching) {
                                    Modifier.pressable(
                                        tier = PressTier.Medium,
                                        onClick = {
                                            haptics(AriaHaptic.MenuOpen)
                                            sourceMenuExpanded = true
                                        }
                                    )
                                } else {
                                    Modifier
                                }
                            )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = if (sourceSwitching) {
                                    "جارٍ التبديل…"
                                } else {
                                    sourceLabel
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (sourceChoice) {
                                Icon(
                                    imageVector = Icons.Default.ArrowDropDown,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                    if (sourceChoice) {
                        AriaMenu(
                            expanded = sourceMenuExpanded,
                            onDismiss = { sourceMenuExpanded = false }
                        ) {
                            sourceOptions.forEachIndexed { index, label ->
                                AriaMenuRow(
                                    label = label,
                                    selected = index == selectedSourceIndex,
                                    trailing = {
                                        if (index == selectedSourceIndex) {
                                            Icon(
                                                imageVector = AriaIcons.Checkmark,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    },
                                    onClick = {
                                        sourceMenuExpanded = false
                                        if (index != selectedSourceIndex) {
                                            onSelectSourceIndex?.invoke(index)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            ActionPillButton(
                icon = Icons.Default.Speed,
                label = "${playbackSpeed}x",
                onClick = onCycleSpeed,
                modifier = Modifier.weight(1f)
            )

            if (onDownloadClick != null) {
                ActionPillButton(
                    icon = AriaIcons.Download,
                    label = "تنزيل",
                    onClick = onDownloadClick,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 3. EPISODES (or the movie note). Subtitles are burned into
        // the video, so there is no subtitle tab to offer.
        if (isTv) {
            Text(
                text = if (episodes.isNotEmpty()) {
                    "الحلقات (${episodes.size})"
                } else {
                    "الحلقات"
                },
                style = MaterialTheme.typography.titleSmall
                    .copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (isTv) {
                // Season Chips (if multiple seasons)
                if (seasonOptions.size > 1) {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsByKey(seasonOptions, id = { it }) { seasonNum ->
                            val isSelected = seasonNum == selectedSeason
                            val haptics = rememberAriaHaptics()
                            AriaChip(
                                shape = CircleShape,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                onClick = {
                                    if (!isSelected) haptics(AriaHaptic.SeasonSwitch)
                                    onSelectSeason(seasonNum)
                                }
                            ) {
                                Text(
                                    text = "الموسم $seasonNum",
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }

                if (seasonEpisodes.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            episodesLoading -> Text(
                                text = "جارٍ تحميل الحلقات...",
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                                fontSize = 14.sp
                            )
                            episodesError != null -> Column(
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = episodesError,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                                    fontSize = 14.sp,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                AriaTextButton(onClick = onRetryEpisodes) {
                                    Text(text = "إعادة المحاولة", fontSize = 14.sp)
                                }
                            }
                            else -> Text(
                                text = "لا توجد حلقات متاحة لهذا الموسم.",
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                                fontSize = 14.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        state = episodesListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 24.dp)
                    ) {
                        if (hasEarlierEpisodes) {
                            item(key = EPISODE_EARLIER_KEY) {
                                EpisodeEarlierRow(onClick = requestEarlierEpisodes)
                            }
                        }
                        itemsByKey(seasonEpisodes, id = { it.id }) { ep ->
                            val isPlayingThis = ep.id == activeId || (ep.season == currentSeason && ep.episode == currentEpisode)

                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isPlayingThis) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                } else {
                                    Color.Transparent
                                },
                                border = if (isPlayingThis) {
                                    BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f))
                                } else null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .pressClickable(tier = PressTier.Large) { onSelectEpisode(ep) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            horizontal = if (isPlayingThis) 12.dp else 6.dp,
                                            vertical = if (isPlayingThis) 12.dp else 8.dp
                                        ),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // Episode Number badge / play state
                                    Box(
                                        modifier = Modifier
                                            .size(if (isPlayingThis) 40.dp else 34.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isPlayingThis) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isPlayingThis) {
                                            Icon(
                                                imageVector = AriaIcons.Play,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        } else {
                                            Text(
                                                text = "${ep.episode}",
                                                color = MaterialTheme.colorScheme.onSurface,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 14.sp
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.width(12.dp))

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = ep.title.ifEmpty { "الحلقة ${ep.episode}" },
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontWeight = if (isPlayingThis) FontWeight.Bold else FontWeight.Medium
                                            ),
                                            color = if (isPlayingThis) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground
                                        )

                                        if (isPlayingThis && ep.overview.isNotEmpty()) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = ep.overview,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.width(8.dp))
                                    EpisodeBadges(
                                        indicators = EpisodeIndicators(
                                            downloaded = ep.isDownloaded,
                                            fillerKind = fillerKindAt(
                                                fillerByAbsolute,
                                                episodesBeforeSeason,
                                                ep.episode
                                            )
                                        ),
                                        iconSize = 18.dp
                                    )
                                }
                            }
                        }
                        if (loadingNextPage || hasLaterEpisodes) {
                            item { EpisodeLoadingRow(remaining = remainingLaterEpisodes) }
                        }
                    }
                }
            } else {
                // Movie Info View
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(16.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Movie, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("فيلم سينمائي", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "يمكنك التحكم في الجودة والسرعة أو تصغير الشاشة من الأزرار أعلاه.",
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionPillButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
        modifier = modifier
            .height(38.dp)
            .clip(CircleShape)
            .touchTargetAtLeast(44.dp)
            .pressable(tier = PressTier.Medium, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}
