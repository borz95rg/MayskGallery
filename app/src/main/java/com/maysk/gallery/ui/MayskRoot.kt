package com.maysk.gallery.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.maysk.gallery.MainViewModel
import com.maysk.gallery.data.DockStyle
import com.maysk.gallery.data.MediaItem
import com.maysk.gallery.update.ApkInstaller


private class ViewerState(val items: List<MediaItem>, val index: Int, val secret: Boolean = false)

@Composable
fun MayskRoot(vm: MainViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()
    MayskTheme(s) {
        RootContent(vm)
    }
}

@Composable
private fun RootContent(vm: MainViewModel) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsStateWithLifecycle()
    val items by vm.items.collectAsStateWithLifecycle()
    val labels by vm.labels.collectAsStateWithLifecycle()
    val meta by vm.meta.collectAsStateWithLifecycle()
    val faces by vm.faces.collectAsStateWithLifecycle()
    val selfieYes by vm.selfieYes.collectAsStateWithLifecycle()
    val selfieNo by vm.selfieNo.collectAsStateWithLifecycle()
    val faceProgress by vm.faceProgress.collectAsStateWithLifecycle()
    val selfieCount = remember(items, meta, faces, selfieYes, selfieNo) {
        items.count { com.maysk.gallery.data.SelfieIndex.isSelfie(it, meta[it.key], faces[it.key], selfieYes, selfieNo) }
    }
    val progress by vm.progress.collectAsStateWithLifecycle()
    val update by vm.update.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val secretItems by vm.secret.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    // Главный экран и нижняя капсула — единая навигация для всех цветовых тем.
    // 0 Галерея, 1 Альбомы, 2 AI, 3 Сейф, 4 Настройки, 5 Главная, 6 Видео, 7 Подборка, 8 Корзина
    var tab by rememberSaveable { mutableIntStateOf(5) }
    var filter by remember { mutableStateOf<Pair<String, List<MediaItem>>?>(null) }
    val pickCover = rememberCoverPicker(vm)
    BackHandler(enabled = tab != 5) { tab = 5 }
    var openAlbum by rememberSaveable { mutableStateOf<String?>(null) }
    var viewer by remember { mutableStateOf<ViewerState?>(null) }
    var editing by remember { mutableStateOf<MediaItem?>(null) }
    var pendingDelete by remember { mutableStateOf<MediaItem?>(null) }
    var pendingBulkDelete by remember { mutableStateOf<List<MediaItem>?>(null) }
    var vaultUnlocked by remember { mutableStateOf(false) }

    // ---- единый режим выбора для галереи, видео, альбомов, поиска и подборок ----
    val selection = rememberSelectionState()
    SelectionScope(selection, "$tab|${openAlbum.orEmpty()}|${filter?.first.orEmpty()}")
    // Объявлен после обработчика вкладок, поэтому «Назад» сначала закрывает выбор.
    BackHandler(enabled = selection.active) { selection.clear() }
    val selectedItems = remember(items, selection.keys) {
        if (selection.keys.isEmpty()) emptyList() else items.filter { it.key in selection.keys }
    }
    val hideProgress by vm.hideProgress.collectAsStateWithLifecycle()
    var hideBatch by remember { mutableStateOf<List<java.io.File>?>(null) }

    // сейф закрывается при выходе из вкладки и при сворачивании приложения
    LaunchedEffect(tab) { if (tab != 3) vaultUnlocked = false }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, s.lockOnBackground) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP && s.lockOnBackground && viewer?.secret != true) vaultUnlocked = false
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    // в сейфе запрещены скриншоты и превью в списке приложений
    val secure = tab == 3 || viewer?.secret == true
    DisposableEffect(secure) {
        val w = ctx.findActivity()?.window
        if (secure) w?.setFlags(
            android.view.WindowManager.LayoutParams.FLAG_SECURE,
            android.view.WindowManager.LayoutParams.FLAG_SECURE,
        )
        onDispose { w?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE) }
    }

    // ---- разрешения ----
    val perms = remember {
        when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            )
            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }
    // Android 14+: пользователь может дать «только выбранные фото» (READ_MEDIA_VISUAL_USER_SELECTED) —
    // это тоже рабочий доступ, MediaStore просто вернёт выбранные файлы.
    fun hasMediaAccess(): Boolean {
        fun ok(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
        return when {
            Build.VERSION.SDK_INT >= 34 ->
                (ok(Manifest.permission.READ_MEDIA_IMAGES) && ok(Manifest.permission.READ_MEDIA_VIDEO)) ||
                    ok(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT >= 33 -> ok(Manifest.permission.READ_MEDIA_IMAGES) || ok(Manifest.permission.READ_MEDIA_VIDEO)
            else -> ok(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }
    fun partialAccess(): Boolean = Build.VERSION.SDK_INT >= 34 &&
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED &&
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(hasMediaAccess()) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
        granted = hasMediaAccess()
        if (granted) {
            vm.reload()
            if (partialAccess()) Toast.makeText(
                ctx, "Открыт доступ только к выбранным фото. Чтобы видеть всю галерею, разрешите «Все фото» в настройках Android.",
                Toast.LENGTH_LONG,
            ).show()
        }
    }
    // Перечитываем MediaStore после возврата из камеры или другого приложения:
    // новые фотографии появляются без ручного перезапуска галереи.
    DisposableEffect(lifecycleOwner, granted) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = hasMediaAccess()
                if (granted) vm.reload()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        if (granted) vm.reload() else permLauncher.launch(perms)
    }

    // ACCESS_MEDIA_LOCATION (Android 10+): без него система вырезает GPS из EXIF фото.
    var locGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 29 ||
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED
        )
    }
    val locLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        locGranted = ok
        vm.setLocationAccess(ok)
    }
    LaunchedEffect(granted, locGranted) {
        if (granted) {
            vm.setLocationAccess(locGranted)
            if (!locGranted) locLauncher.launch(Manifest.permission.ACCESS_MEDIA_LOCATION)
        }
    }

    // ---- удаление в корзину (Android 11+) ----
    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        viewer = null
        vm.reload()
    }
    fun performDelete(itemsToDelete: List<MediaItem>) {
        if (itemsToDelete.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val pi = MediaStore.createTrashRequest(ctx.contentResolver, itemsToDelete.map { it.uri }, true)
                deleteLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
            } catch (e: RuntimeException) {
                // недоступный URI или файл уже удалён другим приложением
                Toast.makeText(ctx, "Не удалось запросить удаление. Обновляю список…", Toast.LENGTH_SHORT).show()
                vm.reload()
            }
        } else {
            // Не удаляем безвозвратно на Android 10 и старше: там нет API
            // системной корзины MediaStore, поэтому безопаснее отменить действие.
            Toast.makeText(
                ctx,
                "Корзина доступна начиная с Android 11. Файлы не удалены.",
                Toast.LENGTH_LONG,
            ).show()
        }
    }


    fun delete(item: MediaItem) {
        if (s.confirmDelete) pendingDelete = item else performDelete(listOf(item))
    }

    /** После копирования в сейф просим систему удалить оригинал (появится диалог подтверждения). */
    fun deleteOriginal(item: MediaItem) {
        if (Build.VERSION.SDK_INT >= 30) {
            val pi = MediaStore.createDeleteRequest(ctx.contentResolver, listOf(item.uri))
            deleteLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
        } else {
            try {
                ctx.contentResolver.delete(item.uri, null, null)
                viewer = null
                vm.reload()
            } catch (e: SecurityException) {
                val ra = if (Build.VERSION.SDK_INT >= 29) e as? android.app.RecoverableSecurityException else null
                if (ra != null) {
                    deleteLauncher.launch(IntentSenderRequest.Builder(ra.userAction.actionIntent.intentSender).build())
                } else {
                    Toast.makeText(ctx, "Не удалось удалить оригинал", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // ---- массовое скрытие в сейф: копия проверена → системный запрос удаления оригиналов ----
    val hideLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        val copies = hideBatch
        hideBatch = null
        if (res.resultCode == android.app.Activity.RESULT_OK) {
            Toast.makeText(ctx, "Скрыто в сейф: ${copies?.size ?: 0}", Toast.LENGTH_SHORT).show()
            selection.clear()
        } else if (copies != null) {
            // Оригиналы остались — убираем копии, чтобы не было дублей.
            vm.discardVaultCopies(copies)
            Toast.makeText(ctx, "Отменено: файлы остались в галерее", Toast.LENGTH_SHORT).show()
        }
        vm.reload()
    }
    fun hideSelected(list: List<MediaItem>) {
        if (Build.VERSION.SDK_INT < 30 || list.isEmpty()) return
        vm.hideManyToVault(list) { okItems, files, failed ->
            if (failed > 0) Toast.makeText(
                ctx, "Не удалось скопировать: $failed ${filesWord(failed)}. Они остались в галерее.", Toast.LENGTH_LONG,
            ).show()
            if (okItems.isEmpty()) return@hideManyToVault
            try {
                hideBatch = files
                val pi = MediaStore.createDeleteRequest(ctx.contentResolver, okItems.map { it.uri })
                hideLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
            } catch (e: RuntimeException) {
                hideBatch = null
                vm.discardVaultCopies(files)
                Toast.makeText(ctx, "Не удалось запросить удаление оригиналов. Сейф не изменён.", Toast.LENGTH_LONG).show()
            }
        }
    }

    LaunchedEffect(message) {
        message?.let {
            Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show()
            vm.messageShown()
        }
    }

    val density = LocalDensity.current
    val navBarBottom = WindowInsets.navigationBars.getBottom(density)
    val navBarDp = with(density) { navBarBottom.toDp() }

    Box(Modifier.fillMaxSize().background(appBackground(s))) {
        // Свой фон-фото поверх цвета темы
        if (s.bgImage.isNotBlank()) {
            AsyncImage(
                model = s.bgImage,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            // Лёгкое затемнение, чтобы текст оставался читаемым
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
        }
        Scaffold(

            containerColor = Color.Transparent,
            // Темы меняют только палитру и эффекты; навигационная структура не меняется.
            topBar = {},
            bottomBar = {},
        ) { pad ->
            // Контент полностью уходит под панель. Никакого прямоугольника/шторки снизу.
            // Только системная навигационная панель (жесты/кнопки Android).
            val bottomPad = navBarDp
            Box(Modifier.padding(pad).padding(bottom = bottomPad).fillMaxSize()) {




                when {
                    !granted -> PermissionScreen { permLauncher.launch(perms) }
                    !loaded -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                        Text("Загрузка…", color = MaterialTheme.colorScheme.onBackground)
                    }
                    else -> when (tab) {
                        0 -> {
                            val photos = remember(items) { items.filterNot { it.isVideo } }
                            GalleryScreen(photos, s, selection, onOpen = { list, i -> viewer = ViewerState(list, i) })
                        }
                        1 -> AlbumsScreen(items, s, openAlbum, { openAlbum = it }, selection) { list, i -> viewer = ViewerState(list, i) }
                        2 -> SearchScreen(items, labels, progress, s, selection) { list, i -> viewer = ViewerState(list, i) }
                        3 -> SecretTab(
                            vault = vm.vault,
                            items = secretItems,
                            s = s,
                            unlocked = vaultUnlocked,
                            onUnlocked = { vaultUnlocked = true },
                        ) { list, i -> viewer = ViewerState(list, i, secret = true) }
                        5 -> HomeScreen(
                            items = items,
                            s = s,
                            onOpen = { list, i -> viewer = ViewerState(list, i) },
                            onFilter = { t, list -> filter = t to list; tab = 7 },
                            onTab = { tab = it },
                            onPick = pickCover,
                            onSelfie = { tab = 14 },
                            meta = meta,
                            selfieCountOverride = selfieCount,
                        )
                        6 -> {
                            val videos = remember(items) { items.filter { it.isVideo } }
                            GalleryScreen(videos, s, selection, title = "Видео",
                                onOpen = { list, i -> viewer = ViewerState(list, i) })
                        }
                        7 -> {
                            val f = filter
                            // Подборка — снимок списка; убираем из неё уже удалённые файлы.
                            val live = remember(f, items) {
                                val existing = items.mapTo(HashSet()) { it.key }
                                (f?.second ?: emptyList()).filter { it.key in existing }
                            }
                            val blocks = remember(live) { singleBlock(live) }
                            Column(Modifier.fillMaxSize()) {
                                if (selection.active) SelectionTopBar(selection, live)
                                else ScreenTitle(f?.first ?: "") {
                                    if (live.isNotEmpty()) TextButton(onClick = { selection.begin() }) { Text("Выбрать") }
                                    androidx.compose.material3.IconButton(onClick = { tab = 5 }) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.ArrowBack, "Назад",
                                            tint = MaterialTheme.colorScheme.onBackground,
                                        )
                                    }
                                }
                                SelectableMediaGrid(
                                    blocks = blocks, s = s, selection = selection,
                                    onOpen = { list, i -> viewer = ViewerState(list, i) },
                                )
                            }
                        }
                        8 -> TrashScreen(s) { list, i -> viewer = ViewerState(list, i) }
                        14 -> SelfieScreen(
                            items = items,
                            meta = meta,
                            faces = faces,
                            yes = selfieYes,
                            no = selfieNo,
                            progress = faceProgress,
                            settings = s,
                            onBack = { tab = 5 },
                            onMark = { item, selfie -> vm.markSelfie(item, selfie) },
                            onOpen = { list, index -> viewer = ViewerState(list, index) },
                        )
                        13 -> PlacesScreen(
                            items = items,
                            meta = meta,
                            s = s,
                            locationGranted = locGranted,
                            onRequestLocation = { locLauncher.launch(Manifest.permission.ACCESS_MEDIA_LOCATION) },
                            onBack = { tab = 5 },
                            onOpen = { list, i -> viewer = ViewerState(list, i) },
                        )
                        in 9..12 -> ExtraFeaturesScreen(
                            feature = when (tab) { 9 -> "memories"; 10 -> "duplicates"; 11 -> "collage"; 12 -> "slideshow"; else -> "map" },
                            items = items,
                            s = s,
                            onOpen = { list, i -> viewer = ViewerState(list, i) },
                            onBack = { tab = 5 },
                        )
                        else -> SettingsScreen(vm, s)
                    }
                }
            }
        }

        if (viewer == null && editing == null && tab != 14) {
            if (selection.active) {
                val allFav = selectedItems.isNotEmpty() && selectedItems.all { it.key in s.favorites }
                SelectionActionBar(
                    count = selectedItems.size,
                    s = s,
                    allFavorite = allFav,
                    onShare = { shareMedia(ctx, selectedItems) },
                    onFavorite = {
                        // Явная команда: если все уже в избранном — убрать, иначе добавить недостающие.
                        vm.setFavorites(selectedItems, favorite = !allFav)
                        Toast.makeText(
                            ctx,
                            if (allFav) "Убрано из избранного: ${selectedItems.size}" else "Добавлено в избранное: ${selectedItems.size}",
                            Toast.LENGTH_SHORT,
                        ).show()
                        selection.clear()
                    },
                    // Скрытие с удалением оригинала требует системного запроса MediaStore (Android 11+).
                    onHide = if (Build.VERSION.SDK_INT >= 30) ({ hideSelected(selectedItems) }) else null,
                    onDelete = { pendingBulkDelete = selectedItems },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            } else {
                OriginalDock(
                    selected = when (tab) { 0 -> 0; 6 -> 2; else -> 1 },
                    s = s,
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) { tab = when (it) { 0 -> 0; 2 -> 6; else -> 5 } }
            }
        }

        hideProgress?.let { (done, total) ->
            AlertDialog(
                onDismissRequest = {},
                title = { Text("Перенос в сейф") },
                text = {
                    Column {
                        Text("Копирование и проверка: $done из $total")
                        Spacer(Modifier.height(12.dp))
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { done.toFloat() / total.coerceAtLeast(1) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Оригиналы будут удалены только после вашего подтверждения.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                confirmButton = {},
                dismissButton = { TextButton(onClick = { vm.cancelHide() }) { Text("Отмена") } },
            )
        }

        pendingBulkDelete?.let { selected ->
            AlertDialog(
                onDismissRequest = { pendingBulkDelete = null },
                title = { Text("Переместить в корзину?") },
                text = { Text("${selected.size} ${filesWord(selected.size)} будет перемещено в корзину Android. Их можно будет восстановить из корзины.") },
                confirmButton = {
                    TextButton(onClick = { pendingBulkDelete = null; performDelete(selected) }) { Text("Удалить (${selected.size})") }
                },
                dismissButton = { TextButton(onClick = { pendingBulkDelete = null }) { Text("Отмена") } },
            )
        }

        pendingDelete?.let { item ->
            AlertDialog(
                onDismissRequest = { pendingDelete = null },
                title = { Text("Переместить в корзину?") },
                text = { Text("Файл «${item.name}» будет перемещён в системную корзину Android.") },
                confirmButton = {
                    TextButton(onClick = { pendingDelete = null; performDelete(listOf(item)) }) { Text("Удалить") }
                },
                dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Отмена") } },
            )
        }

        viewer?.let { v ->
            Viewer(
                items = v.items,
                startIndex = v.index,
                s = s,
                labels = labels,
                onClose = { viewer = null },
                onFavorite = { vm.toggleFavorite(it) },
                onDelete = {
                    if (v.secret) {
                        vm.deleteFromVault(it)
                        viewer = null
                    } else delete(it)
                },
                secretMode = v.secret,
                onEdit = { editing = it },
                onHide = { item ->
                    scope.launch {
                        if (vm.hideToVault(item)) deleteOriginal(item)
                        else Toast.makeText(ctx, "Не удалось спрятать файл", Toast.LENGTH_SHORT).show()
                    }
                },
                onRestore = { item ->
                    vm.restoreFromVault(item) { ok ->
                        Toast.makeText(
                            ctx,
                            if (ok) "Возвращено в Pictures/Restored" else "Не удалось вернуть файл",
                            Toast.LENGTH_SHORT,
                        ).show()
                        if (ok) viewer = null
                    }
                },
            )
        }

        editing?.let { item ->
            EditorScreen(
                item = item,
                s = s,
                onClose = { editing = null },
                onSaved = {
                    editing = null
                    viewer = null
                    vm.reload()
                },
            )
        }
    }

    update?.let { info ->
        AlertDialog(
            onDismissRequest = { vm.dismissUpdate() },
            title = { Text("Доступна версия ${info.version}") },
            text = {
                Text(
                    info.notes.ifBlank { "Вышло обновление Maysk Gallery AI." },
                    maxLines = 12,
                )
            },
            confirmButton = {
                Button(onClick = {
                    vm.dismissUpdate()
                    ApkInstaller.start(ctx, info)
                }) { Text("Обновить") }
            },
            dismissButton = {
                TextButton(onClick = { vm.dismissUpdate() }) { Text("Позже") }
            },
        )
    }
}

@Composable
private fun PermissionScreen(onRequest: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        Text(
            "Maysk Gallery AI",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "Не просто храните фотографии. Управляйте воспоминаниями.\n\nДайте доступ к фото и видео, чтобы показать вашу галерею.",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onRequest) { Text("Разрешить доступ") }
    }
}
