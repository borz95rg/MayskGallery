package com.maysk.gallery.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maysk.gallery.data.MediaItem
import com.maysk.gallery.data.UiSettings
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// ---------------------------------------------------------------------------
// Единое состояние выделения для всех сеток с медиафайлами.
// Хранит только стабильные MediaItem.key, поэтому выбор не теряется при
// recomposition, сортировке и подгрузке миниатюр.
// ---------------------------------------------------------------------------

@Stable
class SelectionState internal constructor(active: Boolean, keys: Set<String>, scope: String) {
    /** Включён ли режим выбора (может быть включён и при нуле выбранных — кнопкой «Выбрать»). */
    var active by mutableStateOf(active)
        private set
    var keys by mutableStateOf(keys)
        private set
    /** Экран/альбом, к которому относится выбор. При смене экрана выбор сбрасывается. */
    internal var scope: String = scope

    val count: Int get() = keys.size
    operator fun contains(key: String): Boolean = key in keys

    /** Войти в режим выбора; если передан файл — сразу отметить его. */
    fun begin(key: String? = null) {
        active = true
        if (key != null && key !in keys) keys = keys + key
    }

    /** Короткое нажатие в режиме выбора. При нуле выбранных режим закрывается. */
    fun toggle(key: String) {
        keys = if (key in keys) keys - key else keys + key
        if (keys.isEmpty()) active = false
    }

    fun select(add: Collection<String>) {
        if (add.isEmpty()) return
        active = true
        keys = keys + add
    }

    /** Группа (день/месяц/всё): если выбрана целиком — снять, иначе (в т.ч. частично) — выбрать всю. */
    fun toggleGroup(group: Collection<String>) {
        if (group.isEmpty()) return
        keys = if (keys.containsAll(group)) keys - group.toSet() else keys + group
        if (keys.isEmpty()) active = false
        else active = true
    }

    /** Используется протягиванием: заменить набор целиком. */
    internal fun replace(newKeys: Set<String>) {
        keys = newKeys
        if (newKeys.isNotEmpty()) active = true
    }

    /** Убрать из выбора файлы, которых больше нет на экране (удалены, недоступны, отфильтрованы). */
    fun retainOnly(existing: Set<String>) {
        if (keys.isEmpty()) return
        val kept = keys.filterTo(HashSet()) { it in existing }
        if (kept.size != keys.size) {
            keys = kept
            if (kept.isEmpty()) active = false
        }
    }

    fun clear() {
        keys = emptySet()
        active = false
    }

    companion object {
        /** Больше этого числа ключи не сохраняются в Bundle (защита от TransactionTooLargeException). */
        private const val MAX_SAVED = 2000

        val Saver = listSaver<SelectionState, String>(
            save = { st ->
                if (st.keys.size > MAX_SAVED) listOf("0", st.scope)
                else listOf(if (st.active) "1" else "0", st.scope) + st.keys
            },
            restore = { list ->
                SelectionState(
                    active = list.getOrNull(0) == "1",
                    keys = list.drop(2).toSet(),
                    scope = list.getOrNull(1).orEmpty(),
                )
            },
        )
    }
}

@Composable
fun rememberSelectionState(): SelectionState =
    rememberSaveable(saver = SelectionState.Saver) { SelectionState(false, emptySet(), "") }

/** Сбрасывает выбор, когда пользователь переходит на другой экран/альбом. Переживает пересоздание процесса. */
@Composable
fun SelectionScope(selection: SelectionState, scope: String) {
    LaunchedEffect(scope) {
        if (selection.scope != scope) {
            selection.clear()
            selection.scope = scope
        }
    }
}

// ---------------------------------------------------------------------------
// Сетка с выбором: долгое нажатие, протягивание, выбор дня/месяца, TalkBack.
// ---------------------------------------------------------------------------

/** Заголовок группы (месяц или день) с возможностью выбрать всю группу. */
data class GridHeader(
    val key: String,
    val title: String,
    val items: List<MediaItem>,
    val large: Boolean,
    /** «день», «месяц» — для подписи кнопки. */
    val unit: String,
)

/** Блок сетки: необязательный заголовок + файлы под ним. */
data class GridBlock(val header: GridHeader?, val items: List<MediaItem>)

/** Одна группа без заголовка (альбом, поиск, подборка). Дубликаты ключей отбрасываются. */
fun singleBlock(items: List<MediaItem>): List<GridBlock> = listOf(GridBlock(null, items.distinctBy { it.key }))

@Composable
fun SelectableMediaGrid(
    blocks: List<GridBlock>,
    s: UiSettings,
    selection: SelectionState,
    onOpen: (list: List<MediaItem>, index: Int) -> Unit,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    contentPadding: PaddingValues = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 110.dp),
    topContent: (@Composable () -> Unit)? = null,
) {
    // Порядок на экране = порядок для открытия просмотрщика и для выбора диапазона.
    val ordered = remember(blocks) {
        val seen = HashSet<String>()
        blocks.flatMap { it.items }.filter { seen.add(it.key) }
    }
    val indexOf = remember(ordered) { HashMap<String, Int>(ordered.size * 2).apply { ordered.forEachIndexed { i, m -> put(m.key, i) } } }
    val allKeys = remember(indexOf) { indexOf.keys.toSet() }

    // Удалённые/исчезнувшие файлы сразу убираем из выбора.
    LaunchedEffect(allKeys) { selection.retainOnly(allKeys) }

    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val edgePx = with(density) { 72.dp.toPx() }
    val maxSpeedPx = with(density) { 18.dp.toPx() }

    val drag = remember { DragSelect() }
    val currentOrdered by rememberUpdatedState(ordered)
    val currentIndexOf by rememberUpdatedState(indexOf)
    val currentOnOpen by rememberUpdatedState(onOpen)

    fun keyAt(pos: Offset): String? {
        val hit = state.layoutInfo.visibleItemsInfo.firstOrNull { info ->
            pos.x >= info.offset.x && pos.x < info.offset.x + info.size.width &&
                pos.y >= info.offset.y && pos.y < info.offset.y + info.size.height
        } ?: return null
        val key = hit.key as? String ?: return null
        return if (key in currentIndexOf) key else null
    }

    /** Обновить диапазон: всё между файлом, с которого начали, и файлом под пальцем. */
    fun extendTo(pos: Offset) {
        val key = keyAt(pos) ?: return
        val idx = currentIndexOf[key] ?: return
        if (idx == drag.lastIndex) return
        drag.lastIndex = idx
        val from = min(drag.anchorIndex, idx)
        val to = max(drag.anchorIndex, idx)
        val range = HashSet<String>(to - from + 1)
        for (i in from..to) range += currentOrdered[i].key
        selection.replace(drag.baseKeys + range)
    }

    // Автопрокрутка, когда палец у верхнего/нижнего края во время протягивания.
    LaunchedEffect(drag.scrolling) {
        while (drag.scrolling && drag.autoScroll != 0f) {
            state.scrollBy(drag.autoScroll)
            drag.lastPos?.let { extendTo(it) }
            delay(16)
        }
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(s.columns),
        state = state,
        modifier = modifier
            .fillMaxSize()
            .pointerInput(state) {
                awaitEachGesture {
                    // Initial: видим события раньше прокрутки, но до долгого нажатия ничего не поглощаем,
                    // поэтому обычный вертикальный скролл работает как раньше.
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val key = keyAt(down.position) ?: return@awaitEachGesture
                    val wasFlinging = state.isScrollInProgress
                    val slop = viewConfiguration.touchSlop

                    // 0 — отмена (скролл/второй палец), 1 — короткое нажатие, null — долгое нажатие
                    val outcome = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        var result = 0
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            if (ev.changes.size > 1) { result = 0; break }
                            val ch = ev.changes.firstOrNull { it.id == down.id }
                            if (ch == null || ch.isConsumed) { result = 0; break }
                            if ((ch.position - down.position).getDistance() > slop) { result = 0; break }
                            if (!ch.pressed) { result = 1; ch.consume(); break }
                        }
                        result
                    }

                    when (outcome) {
                        1 -> {
                            if (wasFlinging) return@awaitEachGesture // касание лишь остановило прокрутку
                            if (selection.active) selection.toggle(key)
                            else {
                                val list = currentOrdered
                                currentOnOpen(list, currentIndexOf[key] ?: 0)
                            }
                        }
                        null -> {
                            // Долгое нажатие: включить выбор, отметить файл, дальше — протягивание.
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            selection.begin(key)
                            drag.start(currentIndexOf[key] ?: 0, selection.keys)
                            while (true) {
                                val ev = awaitPointerEvent(PointerEventPass.Initial)
                                val ch = ev.changes.firstOrNull { it.id == down.id }
                                ev.changes.forEach { it.consume() } // прокрутку и клики под пальцем не пускаем
                                if (ch == null || !ch.pressed) break
                                drag.lastPos = ch.position
                                extendTo(ch.position)
                                val h = size.height.toFloat()
                                drag.setAutoScroll(
                                    when {
                                        ch.position.y < edgePx -> -maxSpeedPx * ((edgePx - ch.position.y) / edgePx).coerceIn(0f, 1f)
                                        ch.position.y > h - edgePx -> maxSpeedPx * ((ch.position.y - (h - edgePx)) / edgePx).coerceIn(0f, 1f)
                                        else -> 0f
                                    }
                                )
                            }
                            drag.stop()
                        }
                        else -> Unit
                    }
                }
            },
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (topContent != null) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "__top", contentType = "top") { topContent() }
        }
        blocks.forEach { block ->
            block.header?.let { h ->
                item(span = { GridItemSpan(maxLineSpan) }, key = "__h_${h.key}", contentType = "header") {
                    GroupHeader(h, selection)
                }
            }
            items(block.items, key = { it.key }, contentType = { "media" }) { item ->
                SelectableCell(
                    item = item,
                    s = s,
                    selecting = selection.active,
                    checked = item.key in selection,
                    onTap = {
                        if (selection.active) selection.toggle(item.key)
                        else onOpen(ordered, indexOf[item.key] ?: 0)
                    },
                    onLongPress = { selection.begin(item.key) },
                )
            }
        }
    }
}

@Stable
private class DragSelect {
    var anchorIndex = 0
    var lastIndex = -1
    var baseKeys: Set<String> = emptySet()
    var lastPos: Offset? = null
    /** Скорость автопрокрутки (обычное поле — не вызывает recomposition на каждом кадре). */
    var autoScroll = 0f
        private set
    /** Состояние меняется только при старте/остановке автопрокрутки. */
    var scrolling by mutableStateOf(false)
        private set

    fun setAutoScroll(speed: Float) {
        autoScroll = speed
        scrolling = speed != 0f
    }

    fun start(anchor: Int, base: Set<String>) {
        anchorIndex = anchor
        lastIndex = anchor
        baseKeys = base
        lastPos = null
    }

    fun stop() {
        setAutoScroll(0f)
        lastPos = null
        lastIndex = -1
    }
}

@Composable
private fun GroupHeader(h: GridHeader, selection: SelectionState) {
    val keys = remember(h.items) { h.items.map { it.key } }
    val selectedCount = keys.count { it in selection }
    val state = when {
        selectedCount == 0 -> ToggleableState.Off
        selectedCount == keys.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, top = if (h.large) 14.dp else 5.dp, bottom = if (h.large) 3.dp else 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            h.title,
            style = if (h.large) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
            fontWeight = if (h.large) FontWeight.SemiBold else FontWeight.Normal,
            color = if (h.large) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (selection.active) {
            val label = if (state == ToggleableState.On) "Снять ${h.unit}" else "Выбрать ${h.unit}"
            Row(
                Modifier
                    .clip(CircleShape)
                    .clickable { selection.toggleGroup(keys) }
                    .padding(start = 10.dp)
                    .semantics { stateDescription = if (selectedCount > 0) "Выбрано $selectedCount из ${keys.size}" else "Не выбрано" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                // onClick = null: нажатие обрабатывает вся строка (больше область касания)
                TriStateCheckbox(state = state, onClick = null, modifier = Modifier.padding(10.dp).size(24.dp))
            }
        }
    }
}

@Composable
private fun SelectableCell(
    item: MediaItem,
    s: UiSettings,
    selecting: Boolean,
    checked: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
) {
    val scale by animateFloatAsState(if (selecting && checked) 0.9f else 1f, label = "selScale")
    val kind = if (item.isVideo) "Видео" else "Фото"
    Box(
        Modifier.semantics(mergeDescendants = true) {
            contentDescription = "$kind ${item.name}"
            if (selecting) {
                selected = checked
                stateDescription = if (checked) "Выбрано" else "Не выбрано"
                onClick(label = if (checked) "Снять выбор" else "Выбрать") { onTap(); true }
            } else {
                onClick(label = "Открыть") { onTap(); true }
                onLongClick(label = "Выбрать") { onLongPress(); true }
            }
        }
    ) {
        // Жесты обрабатывает сетка, поэтому сама миниатюра без clickable.
        MediaThumb(
            item, s, item.key in s.favorites,
            modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale },
            onClick = null,
        )
        if (selecting) {
            if (checked) {
                Box(
                    Modifier.matchParentSize()
                        .graphicsLayer { scaleX = scale; scaleY = scale }
                        .clip(s.shape())
                        .background(Color.Black.copy(alpha = .18f))
                        .border(3.dp, MaterialTheme.colorScheme.primary, s.shape())
                )
            }
            SelectionMark(checked, Modifier.align(Alignment.TopStart).padding(6.dp))
        }
    }
}

@Composable
private fun SelectionMark(checked: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(if (checked) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = .35f))
            .border(1.5.dp, Color.White, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
    }
}

// ---------------------------------------------------------------------------
// Панели режима выбора
// ---------------------------------------------------------------------------

/** Верхняя панель: закрыть, «Выбрано N», «Выбрать всё / Снять всё». */
@Composable
fun SelectionTopBar(selection: SelectionState, visible: List<MediaItem>) {
    val visibleKeys = remember(visible) { visible.map { it.key } }
    val allSelected = visibleKeys.isNotEmpty() && visibleKeys.all { it in selection }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { selection.clear() }) {
            Icon(Icons.Filled.Close, "Закрыть выбор", tint = MaterialTheme.colorScheme.onBackground)
        }
        Text(
            if (selection.count == 0) "Выберите файлы" else "Выбрано: ${selection.count}",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = {
            if (allSelected) selection.toggleGroup(visibleKeys) else selection.select(visibleKeys)
        }, enabled = visibleKeys.isNotEmpty()) {
            Text(if (allSelected) "Снять всё" else "Выбрать всё")
        }
    }
}

/** Нижняя панель массовых действий. Показываются только подключённые действия (null — скрыто). */
@Composable
fun SelectionActionBar(
    count: Int,
    s: UiSettings,
    allFavorite: Boolean,
    onShare: (() -> Unit)?,
    onFavorite: (() -> Unit)?,
    onHide: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val enabled = count > 0
    Row(
        modifier
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .fillMaxWidth()
            .glass(s)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        onShare?.let { ActionButton(Icons.AutoMirrored.Filled.Send, "Поделиться", enabled, it) }
        onFavorite?.let {
            ActionButton(
                if (allFavorite) Icons.Filled.FavoriteBorder else Icons.Filled.Favorite,
                if (allFavorite) "Из избранного" else "В избранное",
                enabled, it,
            )
        }
        onHide?.let { ActionButton(Icons.Filled.Lock, "В сейф", enabled, it) }
        onDelete?.let { ActionButton(Icons.Filled.Delete, "Удалить", enabled, it) }
    }
}

@Composable
private fun ActionButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = .38f)
    Column(
        Modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = color)
        Text(label, color = color, fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 1)
    }
}

/** 1 файл, 2 файла, 5 файлов. */
fun filesWord(n: Int): String {
    val m100 = abs(n) % 100
    val m10 = m100 % 10
    return when {
        m100 in 11..14 -> "файлов"
        m10 == 1 -> "файл"
        m10 in 2..4 -> "файла"
        else -> "файлов"
    }
}
