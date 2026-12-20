package com.example.xcommandcenter.ui.common

import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.xcommandcenter.R
import com.example.xcommandcenter.data.bin.RecycleBin
import com.example.xcommandcenter.data.entity.ImageEntity
import com.example.xcommandcenter.data.repository.ImageRepository
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.ui.AppViewModelProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

/** An item's images (§2.100): adding them (asking for the images folder the first time), and moving one to the bin. */
@OptIn(ExperimentalCoroutinesApi::class)
class ImagesViewModel(private val repo: ImageRepository, private val bin: RecycleBin) : ViewModel() {
    private val owner = MutableStateFlow<ItemRef?>(null)

    val images: StateFlow<List<ImageEntity>> = owner
        .flatMapLatest { ref -> if (ref == null) flowOf(emptyList()) else repo.observeFor(ref) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Pictures waiting for a folder to be chosen before they are added. */
    private var waiting: List<Uri> = emptyList()

    var askFolder by mutableStateOf(false)
        private set
    var adding by mutableStateOf(0)
        private set
    var problem by mutableStateOf<String?>(null)
        private set

    fun bind(ref: ItemRef) {
        owner.value = ref
    }

    fun add(pictures: List<Uri>) {
        val ref = owner.value ?: return
        if (pictures.isEmpty()) return
        viewModelScope.launch {
            if (!repo.hasFolder()) {
                waiting = pictures
                askFolder = true
                return@launch
            }
            problem = null
            adding += pictures.size
            for (p in pictures) {
                try {
                    repo.add(ref, p)
                } catch (e: ImageRepository.ImageException) {
                    problem = e.message
                } catch (e: Exception) {
                    problem = "The image couldn't be added: ${e.message ?: e.javaClass.simpleName}"
                } finally {
                    adding -= 1
                }
            }
        }
    }

    /** The folder chosen in Android's folder picker; the pictures waiting for it are added. */
    fun folderChosen(tree: Uri?) {
        askFolder = false
        val pictures = waiting
        waiting = emptyList()
        if (tree == null) return
        viewModelScope.launch {
            try {
                repo.setFolder(tree)
            } catch (e: Exception) {
                problem = "That folder can't be used: ${e.message ?: e.javaClass.simpleName}"
                return@launch
            }
            add(pictures)
        }
    }

    fun cancelFolder() {
        askFolder = false
        waiting = emptyList()
    }

    fun remove(image: ImageEntity) {
        val ref = owner.value ?: return
        viewModelScope.launch { bin.keepImage(image.id, ref) }
    }

    suspend fun load(image: ImageEntity, size: Int): Bitmap? = repo.load(image, size)
}

/** Where the folder picker starts: Documents on the phone, where the images folder is suggested. */
val documentsFolder: Uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents")

/** The Images section for the item [viewModel] edits; hidden ref (null) until the item is saved. */
@Composable
fun ImagesSection(viewModel: ItemDetailViewModel) {
    val id by viewModel.itemId.collectAsStateWithLifecycle()
    ImagesSection(if (id == 0L) null else viewModel.ref)
}

/**
 * The Images section of a person's, an idea's or a note's page (§2.100): thumbnails in a row, Add
 * (from the gallery or the camera), and a tap opening them full screen. [ref] is null until the
 * item is saved.
 */
@Composable
fun ImagesSection(ref: ItemRef?) {
    SectionTitle("Images")
    if (ref == null) {
        Text("Save it first to add images.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val vm: ImagesViewModel = viewModel(key = "images-${ref.type}-${ref.id}", factory = AppViewModelProvider.Factory)
    LaunchedEffect(ref) { vm.bind(ref) }
    val images by vm.images.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var viewing by rememberSaveable { mutableStateOf<Int?>(null) }
    var cameraFile by rememberSaveable { mutableStateOf<String?>(null) }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { vm.add(it) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val file = cameraFile?.let(::File)
        if (taken && file != null) vm.add(listOf(Uri.fromFile(file)))
    }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { vm.folderChosen(it) }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box {
            TextButton(onClick = { menu = true }) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(18.dp))
                Text("  Add image")
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Choose from gallery") },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_image), contentDescription = null) },
                    onClick = {
                        menu = false
                        gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                )
                DropdownMenuItem(
                    text = { Text("Take a photo") },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_photo_camera), contentDescription = null) },
                    onClick = {
                        menu = false
                        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
                        val file = File(dir, "photo-${System.currentTimeMillis()}.jpg")
                        cameraFile = file.path
                        camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.files", file))
                    },
                )
            }
        }
        if (vm.adding > 0) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
    }
    vm.problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    if (images.isNotEmpty()) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(images, key = { _, image -> image.id }) { i, image ->
                Thumbnail(image, vm, Modifier.size(96.dp).clip(RoundedCornerShape(12.dp)).clickable { viewing = i })
            }
        }
    }

    if (vm.askFolder) {
        AlertDialog(
            onDismissRequest = vm::cancelFolder,
            title = { Text("Choose a folder for images") },
            text = {
                Text(
                    "Images are saved as files in a folder you choose, such as one in Documents, so you can see them in your Files app. " +
                        "Choose a folder, or make a new one with the picker. You can change it later in Settings.",
                )
            },
            confirmButton = { TextButton(onClick = { folder.launch(documentsFolder) }) { Text("Choose folder") } },
            dismissButton = { TextButton(onClick = vm::cancelFolder) { Text("Cancel") } },
        )
    }

    viewing?.let { start ->
        if (images.isEmpty()) {
            viewing = null
        } else {
            ImageViewer(images, start.coerceIn(0, images.lastIndex), vm, onClose = { viewing = null })
        }
    }
}

@Composable
private fun Thumbnail(image: ImageEntity, vm: ImagesViewModel, modifier: Modifier) {
    val px = with(LocalDensity.current) { 96.dp.roundToPx() }
    val bitmap by produceState<Bitmap?>(null, image.fileName) { value = vm.load(image, px * 2) }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        val b = bitmap
        if (b != null) {
            Image(b.asImageBitmap(), contentDescription = "Image", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(painterResource(R.drawable.ic_image), contentDescription = "Image not found in the images folder", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The images full screen, swiped between, with a way to move the one shown to the recycle bin. */
@Composable
private fun ImageViewer(images: List<ImageEntity>, start: Int, vm: ImagesViewModel, onClose: () -> Unit) {
    val pager = rememberPagerState(initialPage = start) { images.size }
    var confirm by remember { mutableStateOf<ImageEntity?>(null) }
    val scope = rememberCoroutineScope()
    val screen = LocalWindowInfo.current.containerSize.let { maxOf(it.width, it.height) }.coerceAtLeast(1)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(pager, modifier = Modifier.fillMaxSize(), key = { images[it].id }) { page ->
                val image = images[page]
                val bitmap by produceState<Bitmap?>(null, image.fileName) { value = vm.load(image, screen) }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val b = bitmap
                    if (b != null) {
                        Image(b.asImageBitmap(), contentDescription = "Image ${page + 1} of ${images.size}", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = Color.White)
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.4f)).padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_close), contentDescription = "Close", tint = Color.White) }
                Text("${pager.currentPage + 1} of ${images.size}", color = Color.White, modifier = Modifier.weight(1f))
                IconButton(onClick = { confirm = images.getOrNull(pager.currentPage) }) {
                    Icon(painterResource(R.drawable.ic_delete), contentDescription = "Move to the recycle bin", tint = Color.White)
                }
            }
        }
        confirm?.let { image ->
            AlertDialog(
                onDismissRequest = { confirm = null },
                title = { Text("Move to the recycle bin?") },
                text = { Text("This image goes to the recycle bin, where it can be put back.") },
                confirmButton = {
                    TextButton(onClick = {
                        confirm = null
                        if (images.size == 1) onClose()
                        scope.launch { vm.remove(image) }
                    }) { Text("Move to bin") }
                },
                dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
            )
        }
    }
}
