package com.music.bitchord.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.model.LikeStatus
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.delay
import kotlin.math.max

private val DotRed = Color(0xFFE60012)
private val DotPanel = Color(0xFF1C1C1E)
private val DotGrey = Color(0xFF8E8E93)

/** 5x7 dot glyphs, rows top to bottom, '#' is a lit dot. */
private val DOT_GLYPHS: Map<Char, List<String>> = mapOf(
    'A' to listOf(".###.", "#...#", "#...#", "#####", "#...#", "#...#", "#...#"),
    'B' to listOf("####.", "#...#", "#...#", "####.", "#...#", "#...#", "####."),
    'C' to listOf(".####", "#....", "#....", "#....", "#....", "#....", ".####"),
    'D' to listOf("####.", "#...#", "#...#", "#...#", "#...#", "#...#", "####."),
    'E' to listOf("#####", "#....", "#....", "####.", "#....", "#....", "#####"),
    'F' to listOf("#####", "#....", "#....", "####.", "#....", "#....", "#...."),
    'G' to listOf(".####", "#....", "#....", "#.###", "#...#", "#...#", ".###."),
    'H' to listOf("#...#", "#...#", "#...#", "#####", "#...#", "#...#", "#...#"),
    'I' to listOf("#####", "..#..", "..#..", "..#..", "..#..", "..#..", "#####"),
    'J' to listOf("..###", "...#.", "...#.", "...#.", "...#.", "#..#.", ".##.."),
    'K' to listOf("#...#", "#..#.", "#.#..", "##...", "#.#..", "#..#.", "#...#"),
    'L' to listOf("#....", "#....", "#....", "#....", "#....", "#....", "#####"),
    'M' to listOf("#...#", "##.##", "#.#.#", "#.#.#", "#...#", "#...#", "#...#"),
    'N' to listOf("#...#", "##..#", "#.#.#", "#..##", "#...#", "#...#", "#...#"),
    'O' to listOf(".###.", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."),
    'P' to listOf("####.", "#...#", "#...#", "####.", "#....", "#....", "#...."),
    'Q' to listOf(".###.", "#...#", "#...#", "#...#", "#.#.#", "#..#.", ".##.#"),
    'R' to listOf("####.", "#...#", "#...#", "####.", "#.#..", "#..#.", "#...#"),
    'S' to listOf(".####", "#....", "#....", ".###.", "....#", "....#", "####."),
    'T' to listOf("#####", "..#..", "..#..", "..#..", "..#..", "..#..", "..#.."),
    'U' to listOf("#...#", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."),
    'V' to listOf("#...#", "#...#", "#...#", "#...#", "#...#", ".#.#.", "..#.."),
    'W' to listOf("#...#", "#...#", "#...#", "#.#.#", "#.#.#", "##.##", "#...#"),
    'X' to listOf("#...#", ".#.#.", "..#..", "..#..", "..#..", ".#.#.", "#...#"),
    'Y' to listOf("#...#", "#...#", ".#.#.", "..#..", "..#..", "..#..", "..#.."),
    'Z' to listOf("#####", "....#", "...#.", "..#..", ".#...", "#....", "#####"),
    '0' to listOf(".###.", "#..##", "#.#.#", "##..#", "#...#", "#...#", ".###."),
    '1' to listOf("..#..", ".##..", "..#..", "..#..", "..#..", "..#..", "#####"),
    '2' to listOf(".###.", "#...#", "....#", "...#.", "..#..", ".#...", "#####"),
    '3' to listOf("#####", "...#.", "..#..", "...#.", "....#", "#...#", ".###."),
    '4' to listOf("...#.", "..##.", ".#.#.", "#..#.", "#####", "...#.", "...#."),
    '5' to listOf("#####", "#....", "####.", "....#", "....#", "#...#", ".###."),
    '6' to listOf("..#..", ".#...", "#....", "####.", "#...#", "#...#", ".###."),
    '7' to listOf("#####", "....#", "...#.", "..#..", ".#...", ".#...", ".#..."),
    '8' to listOf(".###.", "#...#", "#...#", ".###.", "#...#", "#...#", ".###."),
    '9' to listOf(".###.", "#...#", "#...#", ".####", "....#", "...#.", "..#.."),
    ' ' to listOf(".....", ".....", ".....", ".....", ".....", ".....", "....."),
    '.' to listOf(".....", ".....", ".....", ".....", ".....", ".##..", ".##.."),
    ',' to listOf(".....", ".....", ".....", ".....", ".##..", ".##..", ".#..."),
    ':' to listOf(".....", ".##..", ".##..", ".....", ".##..", ".##..", "....."),
    '!' to listOf("..#..", "..#..", "..#..", "..#..", "..#..", ".....", "..#.."),
    '?' to listOf(".###.", "#...#", "....#", "..##.", "..#..", ".....", "..#.."),
    '\'' to listOf("..#..", "..#..", ".#...", ".....", ".....", ".....", "....."),
    '-' to listOf(".....", ".....", ".....", "#####", ".....", ".....", "....."),
    '&' to listOf(".##..", "#..#.", "#.#..", ".#...", "#.#.#", "#..#.", ".##.#"),
    '(' to listOf("...#.", "..#..", ".#...", ".#...", ".#...", "..#..", "...#."),
    ')' to listOf(".#...", "..#..", "...#.", "...#.", "...#.", "..#..", ".#..."),
    '/' to listOf("....#", "....#", "...#.", "..#..", ".#...", "#....", "#...."),
    '+' to listOf(".....", "..#..", "..#..", "#####", "..#..", "..#..", "....."),
)

/**
 * Text drawn as a dot matrix. Latin/digits/punctuation get real dot glyphs;
 * other scripts (Hindi, Arabic...) fall back to spaced monospace so lyrics
 * stay readable instead of turning into blanks.
 */
@Composable
internal fun DotText(
    text: String,
    color: Color = Color.White,
    dot: Dp = 3.dp,
    maxLines: Int = 2,
    modifier: Modifier = Modifier,
) {
    val upper = text.uppercase()
    if (upper.any { it !in DOT_GLYPHS }) {
        Text(
            text = text,
            color = color,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = (dot.value * 6).sp,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier,
        )
        return
    }
    BoxWithConstraints(modifier) {
        val unit = dot
        val charW = unit * 6
        val perLine = max(1, (maxWidth / charW).toInt())
        val words = upper.split(' ')
        val lines = mutableListOf<String>()
        var current = ""
        for (word in words) {
            val next = if (current.isEmpty()) word else "$current $word"
            if (next.length <= perLine) {
                current = next
            } else {
                if (current.isNotEmpty()) lines += current
                current = word.take(perLine)
            }
            if (lines.size >= maxLines) break
        }
        if (current.isNotEmpty() && lines.size < maxLines) lines += current
        Column(verticalArrangement = Arrangement.spacedBy(unit * 2)) {
            lines.forEach { line ->
                Canvas(Modifier.fillMaxWidth().height(unit * 7)) {
                    val step = unit.toPx()
                    val radius = step * 0.42f
                    line.forEachIndexed { ci, ch ->
                        val glyph = DOT_GLYPHS[ch] ?: DOT_GLYPHS.getValue(' ')
                        glyph.forEachIndexed { row, cells ->
                            cells.forEachIndexed { col, cell ->
                                if (cell == '#') {
                                    drawCircle(
                                        color = color,
                                        radius = radius,
                                        center = Offset(
                                            (ci * 6 + col) * step + radius,
                                            row * step + radius,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DotCircleButton(icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(52.dp).clip(CircleShape)
            .background(if (selected) Color.White else DotPanel)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (selected) Color.Black else DotGrey, modifier = Modifier.size(24.dp))
    }
}

private fun dotTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}

/**
 * Dot Matrix player: circular dot-rendered cover with one red dot, dot
 * title, pill mode row, dotted progress with red playhead and big rounded
 * transport blocks. Existing actions row (lyrics/queue/shuffle/repeat/
 * output) is reused untouched below, so nothing functional is lost.
 */
@Composable
internal fun DotMatrixPlayer(
    song: Song,
    artworkUrl: String?,
    isPlaying: Boolean,
    isLoading: Boolean,
    shown: () -> Float,
    durationMs: Long,
    likeStatus: LikeStatus,
    previousEnabled: Boolean,
    nextEnabled: Boolean,
    onToggleLike: () -> Unit,
    onOpenMenu: () -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onSeekFraction: (Float) -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenQueue: () -> Unit,
    actions: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fraction = shown().coerceIn(0f, 1f)
    Column(
        modifier.fillMaxSize().background(Color.Black).statusBarsPadding()
            .navigationBarsPadding().padding(horizontal = 24.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            DotCircleButton(
                if (likeStatus == LikeStatus.LIKE) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                selected = likeStatus == LikeStatus.LIKE,
                onClick = onToggleLike,
            )
            Spacer(Modifier.weight(1f))
            DotCircleButton(Icons.Rounded.MoreHoriz, selected = false, onClick = onOpenMenu)
        }
        // Circular dot-matrix cover: grayscale art under a dot grid, one red dot.
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val size = minOf(maxWidth, 340.dp)
            Box(Modifier.size(size).clip(CircleShape).background(Color(0xFF111111))) {
                AsyncImage(
                    model = artworkUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    colorFilter = ColorFilter.colorMatrix(
                        ColorMatrix().apply { setToSaturation(0f) },
                    ),
                    modifier = Modifier.fillMaxSize(),
                )
                Canvas(Modifier.fillMaxSize()) {
                    val step = this.size.minDimension / 34f
                    val radius = step * 0.34f
                    var row = 0
                    var y = step / 2
                    while (y < this.size.height) {
                        var x = step / 2
                        var col = 0
                        while (x < this.size.width) {
                            val isRed = row == 22 && col == 19
                            drawCircle(
                                color = if (isRed) DotRed else Color.Black.copy(alpha = 0.55f),
                                radius = if (isRed) radius * 1.5f else radius,
                                center = Offset(x, y),
                            )
                            x += step; col++
                        }
                        y += step; row++
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(
            Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(50))
                .background(DotPanel).padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DotCircleButton(Icons.Rounded.Image, selected = true, onClick = {})
            DotCircleButton(com.music.bitchord.ui.icons.BitChordIcons.Lyrics, selected = false, onClick = onOpenLyrics)
            DotCircleButton(Icons.AutoMirrored.Rounded.QueueMusic, selected = false, onClick = onOpenQueue)
        }
        Spacer(Modifier.height(20.dp))
        DotText(song.title, dot = 3.4.dp, maxLines = 2, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Text(song.artist, color = DotGrey, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(18.dp))
        // Dotted progress, red playhead, tap to seek.
        Canvas(
            Modifier.fillMaxWidth().height(28.dp).pointerInput(durationMs) {
                detectTapGestures { offset ->
                    if (size.width > 0) onSeekFraction((offset.x / size.width).coerceIn(0f, 1f))
                }
            },
        ) {
            val cols = 56
            val rows = 4
            val stepX = size.width / cols
            val stepY = size.height / rows
            for (col in 0 until cols) {
                val played = col.toFloat() / cols <= fraction
                for (row in 0 until rows) {
                    drawCircle(
                        color = if (played) Color.White else Color(0xFF3A3A3C),
                        radius = stepY * 0.22f,
                        center = Offset(col * stepX + stepX / 2, row * stepY + stepY / 2),
                    )
                }
            }
            val headX = fraction * size.width
            for (row in 0 until rows + 2) {
                drawCircle(
                    color = DotRed,
                    radius = stepY * 0.3f,
                    center = Offset(headX, (row - 0.5f) * stepY + stepY / 2),
                )
            }
        }
        Row(Modifier.fillMaxWidth()) {
            DotText(dotTime((fraction * durationMs).toLong()), dot = 2.dp, maxLines = 1)
            Spacer(Modifier.weight(1f))
            DotText(dotTime(durationMs), color = DotGrey, dot = 2.dp, maxLines = 1)
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.weight(1f).height(84.dp).clip(RoundedCornerShape(28.dp))
                    .background(DotPanel).clickable(enabled = previousEnabled, onClick = onPrevious),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.SkipPrevious, contentDescription = null, tint = Color.White, modifier = Modifier.size(36.dp))
            }
            Box(
                Modifier.weight(1.4f).height(84.dp).clip(RoundedCornerShape(28.dp))
                    .background(Color.White).clickable(onClick = onPlayPause),
                contentAlignment = Alignment.Center,
            ) {
                if (isLoading) {
                    CircularProgressIndicator(color = Color.Black)
                } else {
                    Icon(
                        if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null, tint = Color.Black, modifier = Modifier.size(40.dp),
                    )
                }
            }
            Box(
                Modifier.weight(1f).height(84.dp).clip(RoundedCornerShape(28.dp))
                    .background(DotPanel).clickable(enabled = nextEnabled, onClick = onNext),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.SkipNext, contentDescription = null, tint = Color.White, modifier = Modifier.size(36.dp))
            }
        }
        Spacer(Modifier.height(14.dp))
        actions()
    }
}

/**
 * Dot-matrix lyrics: same lines, same timings, same tap-to-seek as the
 * normal panel; only the rendering changes. Active line is bright dot
 * text with the sung words lit and the current word marked by the red
 * dot colour; other lines are dim dot text. Word timings are read, never
 * altered.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DotLyricsPanel(
    lines: List<LyricLine>,
    positionMs: () -> Long,
    onSeekToLine: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var now by remember { mutableLongStateOf(positionMs()) }
    LaunchedEffect(lines) {
        while (true) {
            now = positionMs()
            delay(200)
        }
    }
    val active = remember(lines, now) {
        lines.indexOfLast { it.timeMs <= now && it.text.isNotBlank() }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(active) {
        if (active > 2) listState.animateScrollToItem(active - 2)
    }
    if (lines.isEmpty()) {
        Box(modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            DotText("No lyrics", color = DotGrey, dot = 3.dp, maxLines = 1)
        }
        return
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().background(Color.Black).padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        itemsIndexed(lines) { index, line ->
            if (line.text.isBlank()) {
                Spacer(Modifier.height(10.dp))
            } else if (index == active && line.words.isNotEmpty()) {
                FlowRow(
                    Modifier.fillMaxWidth().clickable { onSeekToLine(line.timeMs) },
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    line.words.forEach { word ->
                        val sung = now >= word.startMs
                        val current = sung && now < word.endMs
                        DotText(
                            word.text,
                            color = when {
                                current -> DotRed
                                sung -> Color.White
                                else -> Color(0xFF48484A)
                            },
                            dot = 3.2.dp,
                            maxLines = 1,
                        )
                    }
                }
            } else {
                Box(Modifier.fillMaxWidth().clickable { onSeekToLine(line.timeMs) }) {
                    DotText(
                        line.text,
                        color = when {
                            index == active -> Color.White
                            index < active -> Color(0xFF636366)
                            else -> Color(0xFF3A3A3C)
                        },
                        dot = if (index == active) 3.2.dp else 2.6.dp,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
