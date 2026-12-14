package com.example.pz10gushchinapr24103

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val dark = isSystemInDarkTheme()
            val colors = if (Build.VERSION.SDK_INT >= 31) {
                if (dark) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)
            } else if (dark) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = colors) { GalleryScreen() }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val imageLoader = remember(context) {
        ImageLoader.Builder(context).components { add(VideoFrameDecoder.Factory()) }.build()
    }
    var mediaList by remember { mutableStateOf<List<MediaEntry>>(emptyList()) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<MediaEntry?>(null) }
    var deleteItem by remember { mutableStateOf<MediaEntry?>(null) }
    var showCamera by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var hasPermission by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var cameraPath by rememberSaveable { mutableStateOf("") }

    fun requiredPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    fun checkPermission() = requiredPermissions().any {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    fun message(text: String) { scope.launch { snackbar.showSnackbar(text) } }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasPermission = checkPermission()
        refresh++
    }
    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (it.resultCode == Activity.RESULT_OK) {
            selected = null
            refresh++
            message("Файл удалён")
        }
    }

    fun finishCamera(success: Boolean, isVideo: Boolean) {
        val file = File(cameraPath)
        cameraPath = ""
        if (!success || !file.isFile || file.length() == 0L) {
            file.delete()
            return
        }
        busy = true
        scope.launch {
            try {
                saveMedia(context, Uri.fromFile(file), file.name,
                    if (isVideo) "video/mp4" else "image/jpeg", isVideo)
                refresh++
                message("Файл сохранён")
            } catch (_: Exception) {
                message("Не удалось сохранить файл")
            } finally {
                file.delete()
                busy = false
            }
        }
    }

    val photoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) {
        finishCamera(it, false)
    }
    val videoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) {
        finishCamera(it, true)
    }

    fun openCamera(isVideo: Boolean) {
        try {
            val directory = File(context.cacheDir, "camera").apply { mkdirs() }
            val file = File.createTempFile(if (isVideo) "VID_" else "IMG_",
                if (isVideo) ".mp4" else ".jpg", directory)
            cameraPath = file.absolutePath
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            if (isVideo) videoLauncher.launch(uri) else photoLauncher.launch(uri)
        } catch (_: Exception) {
            if (cameraPath.isNotEmpty()) File(cameraPath).delete()
            cameraPath = ""
            message("Камера недоступна")
        }
    }

    LaunchedEffect(Unit) {
        hasPermission = checkPermission()
        if (!hasPermission) permissionLauncher.launch(requiredPermissions())
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasPermission = checkPermission()
                refresh++
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(refresh, hasPermission) {
        loading = true
        try { mediaList = loadMedia(context) }
        catch (_: Exception) { mediaList = emptyList() }
        finally { loading = false }
    }

    fun copy(item: MediaEntry) {
        busy = true
        scope.launch {
            try {
                val extension = item.name.substringAfterLast('.', "")
                val base = if (extension.isEmpty()) item.name else item.name.substringBeforeLast('.')
                val name = base + "_copy_" + System.currentTimeMillis() +
                    if (extension.isEmpty()) "" else ".$extension"
                saveMedia(context, item.uri, name, item.mimeType, item.isVideo)
                refresh++
                message("Копия сохранена")
            } catch (_: Exception) { message("Не удалось скопировать файл") }
            finally { busy = false }
        }
    }

    fun delete(item: MediaEntry) {
        try {
            val request = MediaStore.createDeleteRequest(context.contentResolver, listOf(item.uri))
            deleteLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
        } catch (_: Exception) {
            scope.launch {
                try {
                    val removed = withContext(Dispatchers.IO) { context.contentResolver.delete(item.uri, null, null) }
                    if (removed > 0) {
                        selected = null
                        refresh++
                        message("Файл удалён")
                    } else message("Не удалось удалить файл")
                } catch (_: Exception) { message("Не удалось удалить файл") }
            }
        }
    }

    fun play(item: MediaEntry) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(item.uri, "video/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        } catch (_: Exception) { message("Видеоплеер недоступен") }
    }

    val filteredMedia = when (selectedTab) {
        1 -> mediaList.filter { !it.isVideo }
        2 -> mediaList.filter { it.isVideo }
        else -> mediaList
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(title = { Text("Моя галерея", fontWeight = FontWeight.Medium) }, actions = {
                TextButton(onClick = { refresh++ }) { Text("Обновить") }
                TextButton(onClick = { permissionLauncher.launch(requiredPermissions()) }) { Text("Доступ") }
            })
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { if (!busy) showCamera = true },
                icon = { Text("+", fontSize = 24.sp) }, text = { Text("Камера") })
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = selectedTab) {
                listOf("Все", "Фото", "Видео").forEachIndexed { index, title ->
                    Tab(selected = selectedTab == index, onClick = { selectedTab = index }, text = { Text(title) })
                }
            }
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                filteredMedia.isEmpty() -> Column(Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (hasPermission) "Медиафайлы не найдены" else "Нет доступа к фотографиям и видео")
                    Spacer(Modifier.height(12.dp))
                    if (!hasPermission) Button(onClick = { permissionLauncher.launch(requiredPermissions()) }) { Text("Предоставить доступ") }
                    else Text("Можно добавить фото или видео через камеру", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> LazyVerticalGrid(columns = GridCells.Fixed(3), modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 88.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(filteredMedia, key = { it.uri.toString() }) { item ->
                        Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant).clickable {
                                if (item.isVideo) play(item) else selected = item
                            }) {
                            AsyncImage(model = item.uri, imageLoader = imageLoader, contentDescription = item.name,
                                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            Text("⋮", color = Color.White, fontSize = 22.sp,
                                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                                    .clickable { selected = item }.padding(horizontal = 10.dp, vertical = 2.dp))
                            if (item.isVideo) Text("▶", color = Color.White, fontSize = 21.sp,
                                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(6.dp)).padding(5.dp))
                        }
                    }
                }
            }
        }
    }

    selected?.let { item ->
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(item.name, maxLines = 2) }, text = {
            Column {
                AsyncImage(model = item.uri, imageLoader = imageLoader, contentDescription = item.name,
                    contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 420.dp))
                if (item.isVideo) Button(onClick = { play(item) }, modifier = Modifier.fillMaxWidth()) { Text("Воспроизвести") }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    TextButton(onClick = { copy(item) }, enabled = !busy) { Text("Копировать") }
                    TextButton(onClick = { deleteItem = item }, enabled = !busy) {
                        Text("Удалить", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { selected = null }) { Text("Закрыть") } })
    }
    deleteItem?.let { item ->
        AlertDialog(onDismissRequest = { deleteItem = null }, title = { Text("Удалить файл?") },
            text = { Text(item.name) },
            confirmButton = { TextButton(onClick = { deleteItem = null; delete(item) }) { Text("Удалить") } },
            dismissButton = { TextButton(onClick = { deleteItem = null }) { Text("Отмена") } })
    }
    if (showCamera) {
        AlertDialog(onDismissRequest = { showCamera = false }, title = { Text("Добавить в галерею") },
            text = { Column {
                Button(onClick = { showCamera = false; openCamera(false) }, modifier = Modifier.fillMaxWidth()) { Text("Сделать фото") }
                OutlinedButton(onClick = { showCamera = false; openCamera(true) }, modifier = Modifier.fillMaxWidth()) { Text("Записать видео") }
            } }, confirmButton = { TextButton(onClick = { showCamera = false }) { Text("Отмена") } })
    }
}
