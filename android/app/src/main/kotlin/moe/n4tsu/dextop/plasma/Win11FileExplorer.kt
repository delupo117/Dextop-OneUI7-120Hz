package moe.n4tsu.dextop.plasma

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.webkit.MimeTypeMap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Windows 11 File Explorer (`This PC`) modeled directly on `screen_5.webp`.
 * Supports sidebar quick-access folders, editable breadcrumb bar, live search,
 * real `/storage/emulated/0` browsing, `StatFs` storage bar, New Folder, Rename,
 * Delete (confirmed), Copy Path, and opening files via `Intent.ACTION_VIEW`.
 */
internal class Win11FileExplorerContent(
    private val context: Context,
    private val host: BookHost,
) {
    private val internalRoot = Environment.getExternalStorageDirectory() ?: File("/storage/emulated/0")

    private var currentPath by mutableStateOf(THIS_PC)
    private val backStack = mutableStateListOf<String>()
    private val forwardStack = mutableStateListOf<String>()
    private var query by mutableStateOf("")
    private var editingPath by mutableStateOf(false)
    private var pathDraft by mutableStateOf(THIS_PC)
    private var refreshTick by mutableIntStateOf(0)
    private var statusToast by mutableStateOf<String?>(null)

    private var showNewFolderDialog by mutableStateOf(false)
    private var newFolderName by mutableStateOf("")
    private var renameTarget by mutableStateOf<File?>(null)
    private var renameDraft by mutableStateOf("")
    private var deleteTarget by mutableStateOf<File?>(null)

    fun navigateTo(path: String) {
        val target = when {
            path.isBlank() || path.equals(THIS_PC, ignoreCase = true) || path.equals("Home", ignoreCase = true) -> THIS_PC
            else -> path
        }
        if (target == currentPath) return
        backStack.add(currentPath)
        forwardStack.clear()
        currentPath = target
        pathDraft = target
        query = ""
        editingPath = false
    }

    private fun goBack() {
        if (backStack.isEmpty()) return
        forwardStack.add(currentPath)
        currentPath = backStack.removeAt(backStack.lastIndex)
        pathDraft = currentPath
        editingPath = false
    }

    private fun goForward() {
        if (forwardStack.isEmpty()) return
        backStack.add(currentPath)
        currentPath = forwardStack.removeAt(forwardStack.lastIndex)
        pathDraft = currentPath
        editingPath = false
    }

    private fun goUp() {
        if (currentPath == THIS_PC) return
        val f = File(currentPath)
        val parent = f.parentFile
        if (parent == null || currentPath == internalRoot.absolutePath) navigateTo(THIS_PC)
        else navigateTo(parent.absolutePath)
    }

    @Composable
    fun Content() {
        val accent = Color(BookStore.accentColorArgb(context))
        val dark = BookStore.visualThemeMode(context) != "fluent_light"
        val bg = if (dark) Color(0xFF191919) else Color(0xFFF9F9F9)
        val toolbarBg = if (dark) Color(0xFF202020) else Color(0xFFF0F0F0)
        val sidebarBg = if (dark) Color(0xFF1C1C1C) else Color(0xFFF3F3F3)
        val cardBg = if (dark) Color(0xFF2B2B2B) else Color(0xFFFFFFFF)
        val borderCol = if (dark) Color(0x1FFFFFFF) else Color(0x18000000)
        val onSurface = if (dark) Color(0xFFF3F3F3) else Color(0xFF1A1A1A)
        val onMuted = if (dark) Color(0xFFB5B5B5) else Color(0xFF5C5C5C)

        val quickFolders = remember {
            listOf(
                QuickFolder("Documents", File(internalRoot, Environment.DIRECTORY_DOCUMENTS), "description", Color(0xFF90A4AE)),
                QuickFolder("Downloads", File(internalRoot, Environment.DIRECTORY_DOWNLOADS), "download", Color(0xFF26A69A)),
                QuickFolder("Music", File(internalRoot, Environment.DIRECTORY_MUSIC), "music_note", Color(0xFFFF8A65)),
                QuickFolder("Pictures", File(internalRoot, Environment.DIRECTORY_PICTURES), "image", Color(0xFF42A5F5)),
                QuickFolder("Videos", File(internalRoot, Environment.DIRECTORY_MOVIES), "movie", Color(0xFFAB47BC)),
            )
        }

        Column(Modifier.fillMaxSize().background(bg)) {
            // Toolbar: navigation arrows, breadcrumb, search, New folder
            Row(
                Modifier.fillMaxWidth().height(50.dp).background(toolbarBg)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ToolbarIcon("arrow_back", backStack.isNotEmpty(), onSurface, onMuted) { goBack() }
                ToolbarIcon("arrow_forward", forwardStack.isNotEmpty(), onSurface, onMuted) { goForward() }
                ToolbarIcon("arrow_upward", currentPath != THIS_PC, onSurface, onMuted) { goUp() }
                ToolbarIcon("refresh", true, onSurface, onMuted) { refreshTick++ }

                // Breadcrumb / editable path bar
                Box(
                    Modifier.weight(1f).height(34.dp).clip(RoundedCornerShape(6.dp))
                        .background(cardBg).border(1.dp, borderCol, RoundedCornerShape(6.dp))
                        .clickable {
                            pathDraft = if (currentPath == THIS_PC) internalRoot.absolutePath else currentPath
                            editingPath = true
                        }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (editingPath) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            BasicTextField(
                                value = pathDraft,
                                onValueChange = { pathDraft = it },
                                singleLine = true,
                                textStyle = TextStyle(color = onSurface, fontSize = 13.sp),
                                cursorBrush = SolidColor(accent),
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                "Go",
                                color = accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable {
                                    navigateTo(pathDraft.trim())
                                    editingPath = false
                                }.padding(start = 8.dp),
                            )
                        }
                    } else {
                        BreadcrumbRow(onSurface, onMuted)
                    }
                }

                if (currentPath != THIS_PC) {
                    Box(
                        Modifier.height(34.dp).clip(RoundedCornerShape(6.dp))
                            .background(cardBg).border(1.dp, borderCol, RoundedCornerShape(6.dp))
                            .clickable { newFolderName = "New folder"; showNewFolderDialog = true }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Sym("create_new_folder", accent, 16.dp)
                            Text("New", color = onSurface, fontSize = 12.sp)
                        }
                    }
                }

                // Search box
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search", fontSize = 12.sp, color = onMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(6.dp),
                    leadingIcon = { Sym("search", onMuted, 16.dp) },
                    modifier = Modifier.width(190.dp).height(44.dp).border(1.dp, borderCol, RoundedCornerShape(6.dp)),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = cardBg,
                        unfocusedContainerColor = cardBg,
                        focusedIndicatorColor = accent,
                        unfocusedIndicatorColor = Color.Transparent,
                        focusedTextColor = onSurface,
                        unfocusedTextColor = onSurface,
                    ),
                )
            }

            // Body: Sidebar + main pane
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    Modifier.width(196.dp).fillMaxHeight().background(sidebarBg).padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    SidebarItem("This PC", "computer", Color(0xFF4FC3F7), currentPath == THIS_PC, accent, onSurface, onMuted) {
                        navigateTo(THIS_PC)
                    }
                    quickFolders.forEach { q ->
                        SidebarItem(q.name, q.symbol, q.tint, currentPath == q.dir.absolutePath, accent, onSurface, onMuted) {
                            navigateTo(q.dir.absolutePath)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    SidebarItem(
                        "Internal (C:)",
                        "hard_drive",
                        Color(0xFFB0BEC5),
                        currentPath == internalRoot.absolutePath,
                        accent,
                        onSurface,
                        onMuted,
                    ) { navigateTo(internalRoot.absolutePath) }
                }

                Box(Modifier.weight(1f).fillMaxHeight().padding(18.dp)) {
                    @Suppress("UNUSED_EXPRESSION") refreshTick
                    if (currentPath == THIS_PC) {
                        ThisPcView(quickFolders, accent, cardBg, borderCol, onSurface, onMuted)
                    } else {
                        DirectoryView(File(currentPath), accent, cardBg, borderCol, onSurface, onMuted)
                    }
                }
            }

            // Status bar
            statusToast?.let { msg ->
                Row(
                    Modifier.fillMaxWidth().background(toolbarBg).padding(horizontal = 14.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(msg, color = onMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                    Text("Dismiss", color = accent, fontSize = 11.sp, modifier = Modifier.clickable { statusToast = null })
                }
            }
        }

        if (showNewFolderDialog) {
            AlertDialog(
                onDismissRequest = { showNewFolderDialog = false },
                title = { Text("New folder") },
                text = {
                    TextField(
                        value = newFolderName,
                        onValueChange = { newFolderName = it },
                        singleLine = true,
                    )
                },
                confirmButton = {
                    Button(onClick = {
                        val name = newFolderName.trim()
                        if (name.isNotEmpty() && !name.contains('/')) {
                            val dir = File(currentPath, name)
                            statusToast = if (dir.mkdirs()) "Created $name" else "Could not create $name"
                            refreshTick++
                        }
                        showNewFolderDialog = false
                    }) { Text("Create") }
                },
                dismissButton = { TextButton(onClick = { showNewFolderDialog = false }) { Text("Cancel") } },
            )
        }

        renameTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { renameTarget = null },
                title = { Text("Rename") },
                text = { TextField(value = renameDraft, onValueChange = { renameDraft = it }, singleLine = true) },
                confirmButton = {
                    Button(onClick = {
                        val nextName = renameDraft.trim()
                        if (nextName.isNotEmpty() && !nextName.contains('/')) {
                            val dest = File(target.parentFile, nextName)
                            statusToast = if (target.renameTo(dest)) "Renamed to $nextName" else "Rename failed"
                            refreshTick++
                        }
                        renameTarget = null
                    }) { Text("Rename") }
                },
                dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } },
            )
        }

        deleteTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { deleteTarget = null },
                title = { Text("Delete \"${target.name}\"?") },
                text = { Text(if (target.isDirectory) "This will delete the folder and its contents." else "This file will be permanently removed.") },
                confirmButton = {
                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC42B1C)),
                        onClick = {
                            val ok = runCatching { if (target.isDirectory) target.deleteRecursively() else target.delete() }.getOrDefault(false)
                            statusToast = if (ok) "Deleted ${target.name}" else "Delete failed"
                            refreshTick++
                            deleteTarget = null
                        },
                    ) { Text("Delete", color = Color.White) }
                },
                dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } },
            )
        }
    }

    @Composable
    private fun ToolbarIcon(symbol: String, enabled: Boolean, onSurface: Color, onMuted: Color, onClick: () -> Unit) {
        Box(
            Modifier.size(32.dp).clip(RoundedCornerShape(6.dp)).clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Sym(symbol, if (enabled) onSurface else onMuted.copy(alpha = 0.4f), 18.dp)
        }
    }

    @Composable
    private fun BreadcrumbRow(onSurface: Color, onMuted: Color) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Sym("computer", onMuted, 16.dp)
            Text(">", color = onMuted, fontSize = 12.sp)
            Text(
                "This PC",
                color = if (currentPath == THIS_PC) onSurface else onMuted,
                fontSize = 13.sp,
                modifier = Modifier.clickable { navigateTo(THIS_PC) },
            )
            if (currentPath != THIS_PC) {
                val rel = currentPath.removePrefix(internalRoot.absolutePath).trimStart('/')
                Text(">", color = onMuted, fontSize = 12.sp)
                Text(
                    "Internal (C:)",
                    color = if (rel.isEmpty()) onSurface else onMuted,
                    fontSize = 13.sp,
                    modifier = Modifier.clickable { navigateTo(internalRoot.absolutePath) },
                )
                if (rel.isNotEmpty()) {
                    var acc = internalRoot.absolutePath
                    rel.split('/').filter { it.isNotEmpty() }.forEach { seg ->
                        acc = "$acc/$seg"
                        val target = acc
                        Text(">", color = onMuted, fontSize = 12.sp)
                        Text(
                            seg,
                            color = onSurface,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { navigateTo(target) },
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun SidebarItem(
        label: String,
        symbol: String,
        iconTint: Color,
        selected: Boolean,
        accent: Color,
        onSurface: Color,
        onMuted: Color,
        onClick: () -> Unit,
    ) {
        Row(
            Modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(6.dp))
                .background(if (selected) Color(0x1CFFFFFF) else Color.Transparent)
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.width(3.dp).height(14.dp).clip(RoundedCornerShape(2.dp)).background(if (selected) accent else Color.Transparent))
            Sym(symbol, iconTint, 18.dp, filled = true)
            Text(
                label,
                color = if (selected) onSurface else onMuted,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    @Composable
    private fun ThisPcView(
        folders: List<QuickFolder>,
        accent: Color,
        cardBg: Color,
        borderCol: Color,
        onSurface: Color,
        onMuted: Color,
    ) {
        val needle = query.trim().lowercase()
        val shownFolders = folders.filter { needle.isEmpty() || it.name.lowercase().contains(needle) }
        val storage = remember(refreshTick) {
            runCatching {
                val stat = StatFs(internalRoot.absolutePath)
                val total = stat.totalBytes
                val avail = stat.availableBytes
                total to avail
            }.getOrDefault(0L to 0L)
        }
        val usedFraction = if (storage.first > 0L) ((storage.first - storage.second).toFloat() / storage.first).coerceIn(0f, 1f) else 0f

        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Folders (${shownFolders.size})", color = onSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(shownFolders, key = { it.name }) { q ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                .background(cardBg).border(1.dp, borderCol, RoundedCornerShape(8.dp))
                                .clickable { navigateTo(q.dir.absolutePath) }
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                Modifier.size(38.dp).clip(RoundedCornerShape(8.dp)).background(q.tint.copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center,
                            ) { Sym(q.symbol, q.tint, 24.dp, filled = true) }
                            Text(q.name, color = onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Devices and drives", color = onSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    Modifier.width(340.dp).clip(RoundedCornerShape(8.dp))
                        .background(cardBg).border(1.dp, borderCol, RoundedCornerShape(8.dp))
                        .clickable { navigateTo(internalRoot.absolutePath) }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Sym("hard_drive", onMuted, 36.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Internal (C:)", color = onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Box(
                            Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(3.dp))
                                .background(Color(0x28FFFFFF)),
                        ) {
                            Box(
                                Modifier.fillMaxWidth(usedFraction).fillMaxHeight()
                                    .background(if (usedFraction > 0.9f) Color(0xFFC42B1C) else accent),
                            )
                        }
                        Text(
                            "${formatGb(storage.second)} free of ${formatGb(storage.first)}",
                            color = onMuted,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun DirectoryView(
        dir: File,
        accent: Color,
        cardBg: Color,
        borderCol: Color,
        onSurface: Color,
        onMuted: Color,
    ) {
        val needle = query.trim().lowercase()
        val entries = remember(dir.absolutePath, refreshTick, needle) {
            runCatching {
                dir.listFiles().orEmpty()
                    .filter { needle.isEmpty() || it.name.lowercase().contains(needle) }
                    .sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
            }.getOrDefault(emptyList())
        }
        val sdf = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

        Column(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(cardBg).border(1.dp, borderCol, RoundedCornerShape(8.dp))) {
            Row(Modifier.fillMaxWidth().background(Color(0x14FFFFFF)).padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text("Name", color = onMuted, fontSize = 12.sp, modifier = Modifier.weight(2.2f))
                Text("Date modified", color = onMuted, fontSize = 12.sp, modifier = Modifier.width(140.dp))
                Text("Size", color = onMuted, fontSize = 12.sp, modifier = Modifier.width(90.dp))
                Spacer(Modifier.width(32.dp))
            }
            if (entries.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (!dir.canRead()) "Permission denied for ${dir.name}" else "This folder is empty.",
                        color = onMuted,
                        fontSize = 13.sp,
                    )
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(entries, key = { it.absolutePath }) { file ->
                        var menuOpen by remember { mutableStateOf(false) }
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    if (file.isDirectory) navigateTo(file.absolutePath) else openFile(file)
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                Modifier.weight(2.2f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Sym(
                                    if (file.isDirectory) "folder" else fileIcon(file),
                                    if (file.isDirectory) Color(0xFFFFCA28) else accent,
                                    20.dp,
                                    filled = file.isDirectory,
                                )
                                Text(file.name, color = onSurface, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(sdf.format(Date(file.lastModified())), color = onMuted, fontSize = 12.sp, modifier = Modifier.width(140.dp))
                            Text(if (file.isDirectory) "" else formatSize(file.length()), color = onMuted, fontSize = 12.sp, modifier = Modifier.width(90.dp))
                            Box {
                                Sym("more_horiz", onMuted, 18.dp, modifier = Modifier.clickable { menuOpen = true })
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    DropdownMenuItem(text = { Text("Open") }, onClick = {
                                        menuOpen = false
                                        if (file.isDirectory) navigateTo(file.absolutePath) else openFile(file)
                                    })
                                    DropdownMenuItem(text = { Text("Copy path") }, onClick = {
                                        menuOpen = false
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("path", file.absolutePath))
                                        statusToast = "Copied path"
                                    })
                                    DropdownMenuItem(text = { Text("Rename") }, onClick = {
                                        menuOpen = false
                                        renameDraft = file.name
                                        renameTarget = file
                                    })
                                    DropdownMenuItem(text = { Text("Delete") }, onClick = {
                                        menuOpen = false
                                        deleteTarget = file
                                    })
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun openFile(file: File) {
        val ext = file.extension.lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.fromFile(file), mime)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { context.startActivity(intent) }
            .onFailure { statusToast = "Cannot open ${file.name}: ${it.javaClass.simpleName}" }
    }

    private fun fileIcon(file: File): String = when (file.extension.lowercase()) {
        "png", "jpg", "jpeg", "webp", "gif" -> "image"
        "mp4", "mkv", "mov", "webm" -> "movie"
        "mp3", "flac", "wav", "ogg", "m4a" -> "music_note"
        "apk" -> "android"
        "zip", "tar", "gz", "7z" -> "folder_zip"
        else -> "description"
    }

    private fun formatGb(bytes: Long): String = String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0))

    private fun formatSize(bytes: Long): String = when {
        bytes >= 1_073_741_824L -> String.format(Locale.US, "%.1f GB", bytes / 1_073_741_824.0)
        bytes >= 1_048_576L -> String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)
        bytes >= 1_024L -> String.format(Locale.US, "%.0f KB", bytes / 1_024.0)
        else -> "$bytes B"
    }

    private data class QuickFolder(val name: String, val dir: File, val symbol: String, val tint: Color)

    companion object {
        const val THIS_PC = "this_pc"
    }
}
