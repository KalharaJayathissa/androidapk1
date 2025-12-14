package com.example.myapplication

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.launch

// Data model for our folders
data class ImageFolder(
    val file: File,
    val name: String,
    val isHidden: Boolean
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            // Material Theme wrapper
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    FolderHiderApp()
                }
            }
        }
    }

    @Composable

    fun FolderHiderApp() {
        // State to hold our list of folders
        var folders by remember { mutableStateOf(listOf<ImageFolder>()) }
        // State to check if we have permission
        var hasPermission by remember { mutableStateOf(checkPermission()) }

        // --- FIX 1: Create a scope to run background tasks ---
        val scope = rememberCoroutineScope()

        // Initial scan when app opens
        LaunchedEffect(hasPermission) {
            if (hasPermission) {
                folders = scanForFolders()
            }
        }

        Column(modifier = Modifier.padding(16.dp)) {
            Text("Hidden Folder Manager", style = MaterialTheme.typography.headlineMedium)
            Spacer(modifier = Modifier.height(20.dp))

            if (!hasPermission) {
                Button(onClick = { requestPermission() }) {
                    Text("Grant 'All Files Access' Permission")
                }
            } else {
                LazyColumn {
                    items(folders) { folder ->
                        FolderRow(folder = folder, onToggle = {
                            // --- FIX 2: Use scope.launch to call suspend functions ---
                            scope.launch {
                                toggleFolderVisibility(folder) // Rename the folder
                                folders = scanForFolders()     // Re-scan (Suspend function)
                            }
                        })
                    }
                }
            }
        }
    }

    @Composable
    fun FolderRow(folder: ImageFolder, onToggle: () -> Unit) {
        Card(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
        ) {
            Row(
                modifier = Modifier.padding(16.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(text = folder.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = if (folder.isHidden) "Status: Hidden" else "Status: Visible",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (folder.isHidden) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                }
                // The Switch
                Switch(
                    checked = folder.isHidden,
                    onCheckedChange = { onToggle() }
                )
            }
        }
    }

    // --- LOGIC HELPER FUNCTIONS ---

    // 1. Scan phone storage for folders
//    private fun scanForFolders(): List<ImageFolder> {
//        val root = Environment.getExternalStorageDirectory()
//        val foundFolders = mutableListOf<ImageFolder>()
//
//        // Simple walker to look for folders inside standard directories
//        // (DCIM, Pictures, Download) to save time
//        val targetDirs = listOf("DCIM", "Pictures", "Download")
//
//        targetDirs.forEach { dirName ->
//            val dir = File(root, dirName)
//            if (dir.exists() && dir.isDirectory) {
//                dir.listFiles()?.forEach { file ->
//                    if (file.isDirectory) {
//                        val isHidden = file.name.startsWith(".")
//                        // Clean name for display (remove the dot if hidden)
//                        val displayName = if (isHidden) file.name.substring(1) else file.name
//                        foundFolders.add(ImageFolder(file, displayName, isHidden))
//                    }
//                }
//            }
//        }
//        return foundFolders
//    }

    // --- UPDATED LOGIC HELPER FUNCTIONS ---

    private suspend fun scanForFolders(): List<ImageFolder> {
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val root = Environment.getExternalStorageDirectory()
            val foundFolders = mutableListOf<ImageFolder>()

            // 1. Get ALL folders in the root directory
            val topLevelFiles = root.listFiles() ?: emptyArray()

            for (file in topLevelFiles) {
                if (file.isDirectory) {
                    // 2. IMPORTANT: Skip the "Android" folder to avoid scanning app data
                    // Also skip hidden system caches if you want
                    if (file.name != "Android" && file.name != "data" && file.name != "obb") {
                        recursiveScan(file, foundFolders)
                    }
                }
            }

            // Sort the list so hidden folders (starting with dot) appear at the top or bottom as you prefer
            // This sorts alphabetically, ignoring case
            foundFolders.sortedBy { it.name.lowercase() }
        }
    }

    // This function calls itself to go deep into every folder
    private fun recursiveScan(directory: File, resultList: MutableList<ImageFolder>) {
        val files = directory.listFiles() ?: return

        var containsImages = false

        for (file in files) {
            if (file.isDirectory) {
                // If it's a folder, GO DEEPER (Recursion)
                // Skip hidden system folders like .thumbnails to save time
                if (file.name != ".thumbnails") {
                    recursiveScan(file, resultList)
                }
            } else {
                // If it's a file, check if it is an image
                if (isImageFile(file)) {
                    containsImages = true
                }
            }
        }

        // Only add this folder to the list if it actually contains images
        if (containsImages) {
            val isHidden = directory.name.startsWith(".")
            val displayName = if (isHidden) directory.name.substring(1) else directory.name
            resultList.add(ImageFolder(directory, displayName, isHidden))
        }
    }

    // Helper to check file extensions
    private fun isImageFile(file: File): Boolean {
        val name = file.name.lowercase()
        return name.endsWith(".jpg") ||
                name.endsWith(".jpeg") ||
                name.endsWith(".png") ||
                name.endsWith(".webp")
    }

    // 2. Logic to rename the folder
    private fun toggleFolderVisibility(folder: ImageFolder) {
        val parent = folder.file.parentFile
        val newName = if (folder.isHidden) {
            // Unhide: Remove the dot
            folder.name // our name variable already has the dot removed if hidden? No, let's trust the logic below
            folder.file.name.substring(1)
        } else {
            // Hide: Add the dot
            ".${folder.name}"
        }

        val newFile = File(parent, newName)
        folder.file.renameTo(newFile)
    }

    // 3. Permission Checks
    private fun checkPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true // For older Androids, simplified for this example
        }
    }

    private fun requestPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                intent.addCategory("android.intent.category.DEFAULT")
                intent.data = Uri.parse("package:$packageName")
                startActivityForResult(intent, 100)
            } catch (e: Exception) {
                val intent = Intent()
                intent.action = Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION
                startActivityForResult(intent, 100)
            }
        }
    }
}