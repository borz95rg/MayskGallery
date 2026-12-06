package com.maysk.gallery.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.maysk.gallery.data.MediaItem
import com.maysk.gallery.data.UiSettings
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun localDate(millis: Long): LocalDate =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()

private val ru = Locale("ru")
private val monthFormat = DateTimeFormatter.ofPattern("LLLL yyyy", ru)
private val dayFormat = DateTimeFormatter.ofPattern("d MMMM yyyy", ru)
private fun monthTitle(month: YearMonth) = month.atDay(1).format(monthFormat).replaceFirstChar { it.uppercase(ru) }
private fun dayTitle(day: LocalDate, today: LocalDate): String = when (day) {
    today -> "Сегодня"
    today.minusDays(1) -> "Вчера"
    else -> day.format(dayFormat).replaceFirstChar { it.uppercase(ru) }
}

/**
 * Общая галерея и вкладка «Видео». Выбор (долгое нажатие, протягивание, день/месяц)
 * живёт в общем [SelectionState], а действия над выбранным — в нижней панели MayskRoot.
 */
@Composable
fun GalleryScreen(
    items: List<MediaItem>,
    s: UiSettings,
    selection: SelectionState,
    onOpen: (list: List<MediaItem>, index: Int) -> Unit,
    title: String = "Maysk Gallery",
) {
    var onlyFav by rememberSaveable { mutableStateOf(false) }
    val shown = remember(items, s.favorites, onlyFav) {
        if (onlyFav) items.filter { it.key in s.favorites } else items
    }
    // Раскладка не меняется при входе в выбор, иначе сетка «прыгнет» под пальцем во время протягивания.
    val showMonths = s.groupByDate
    val blocks = remember(shown, showMonths, s.showDates) {
        if (!showMonths) return@remember singleBlock(shown)
        val today = LocalDate.now()
        val out = ArrayList<GridBlock>()
        shown.groupBy { YearMonth.from(localDate(it.dateMillis)) }.toList().sortedByDescending { it.first }
            .forEach { (month, monthItems) ->
                out += GridBlock(GridHeader("m_$month", monthTitle(month), monthItems, large = true, unit = "месяц"), emptyList())
                val days = monthItems.groupBy { localDate(it.dateMillis) }.toList().sortedByDescending { it.first }
                days.forEach { (day, dayItems) ->
                    val header = if (s.showDates) GridHeader("d_$day", dayTitle(day, today), dayItems, large = false, unit = "день") else null
                    out += GridBlock(header, dayItems)
                }
            }
        out
    }

    Column(Modifier.fillMaxSize()) {
        if (selection.active) {
            SelectionTopBar(selection, shown)
        } else {
            ScreenTitle(title) {
                TextButton(onClick = { selection.begin() }, enabled = shown.isNotEmpty()) { Text("Выбрать") }
                IconButton(onClick = { onlyFav = !onlyFav }) {
                    Icon(
                        if (onlyFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = if (onlyFav) "Показать все файлы" else "Показать только избранное",
                        tint = if (onlyFav) Color(0xFFFF4D8D) else MaterialTheme.colorScheme.onBackground,
                    )
                }
            }
        }
        if (shown.isEmpty()) {
            Text(
                if (onlyFav) "В избранном пока пусто" else "Фото и видео не найдены",
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp),
            )
        }
        SelectableMediaGrid(blocks = blocks, s = s, selection = selection, onOpen = onOpen)
    }
}
