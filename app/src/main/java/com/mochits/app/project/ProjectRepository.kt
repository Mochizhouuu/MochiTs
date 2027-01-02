package com.mochits.app.project

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.mochits.app.model.Layer
import com.mochits.app.model.TextStyleConfig
import com.mochits.app.util.atomicReplace
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import com.mochits.app.util.Logger

@Singleton
class ProjectRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val projectDao: ProjectDao
) {
    private val gson = Gson()
    private val fileStore = ProjectFileStore(context)
    private val layerSerializer = com.mochits.app.editor.LayerSerializer()

    fun getAllProjects(): Flow<List<ProjectEntity>> = projectDao.getAllProjects()

    fun getAllFolders(): Flow<List<ProjectFolderEntity>> = projectDao.getAllFolders()

    suspend fun getProject(id: String): ProjectEntity? {
        return try {
            projectDao.getProjectById(id)
        } catch (e: Exception) {
            null
        }
    }

    suspend fun createProject(
        title: String,
        width: Int,
        height: Int,
        imageUri: android.net.Uri? = null,
        isTransparent: Boolean = false,
        backgroundColor: Int = android.graphics.Color.WHITE,
        folderId: String? = null
    ): ProjectEntity = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        var thumbnailPath: String? = null

        val projectDir = fileStore.projectDir(id)
        val imageFile = fileStore.baseImage(id)

        var finalWidth = width.coerceIn(1, 32768)
        var finalHeight = height.coerceIn(1, 32768)

        if (imageUri != null) {
            try {
                // Decode bounds first to check image dimensions
                val boundsOptions = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(imageUri)?.use { input ->
                    android.graphics.BitmapFactory.decodeStream(input, null, boundsOptions)
                }

                val originalWidth = boundsOptions.outWidth
                val originalHeight = boundsOptions.outHeight

                if (originalWidth > 0 && originalHeight > 0) {
                    finalWidth = originalWidth
                    finalHeight = originalHeight

                    var sampleSize = 1
                    // Max total pixels limit before downsampling for memory safety (e.g. 50 MP)
                    val maxPixelCount = 50_000_000L
                    while ((originalWidth.toLong() / sampleSize) * (originalHeight.toLong() / sampleSize) > maxPixelCount) {
                        sampleSize *= 2
                    }

                    val decodeOptions = android.graphics.BitmapFactory.Options().apply {
                        inSampleSize = sampleSize
                        inMutable = true
                    }

                    val decodedBmp = context.contentResolver.openInputStream(imageUri)?.use { input ->
                        android.graphics.BitmapFactory.decodeStream(input, null, decodeOptions)
                    }

                    if (decodedBmp != null) {
                        finalWidth = decodedBmp.width
                        finalHeight = decodedBmp.height
                        // Thumbnail terpisah (B8) sebelum bitmap di-recycle.
                        val thumbFile = java.io.File(projectDir, "thumbnail.jpg")
                        if (com.mochits.app.util.writeThumbnail(decodedBmp, thumbFile)) {
                            thumbnailPath = thumbFile.absolutePath
                        }
                        val tmpFile = java.io.File(imageFile.parentFile, "${imageFile.name}.tmp")
                        FileOutputStream(tmpFile).use { output ->
                            decodedBmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output)
                            output.flush()
                            try { output.fd.sync() } catch (_: Exception) {}
                        }
                        decodedBmp.recycle()
                        atomicReplace(tmpFile, imageFile)
                    }
                }
            } catch (t: Throwable) {
                Logger.e("Error: ${t.message}", t)
            }
        }

        if (thumbnailPath == null) {
            // Create canvas bitmap with specified width/height and background color
            try {
                val bmp = android.graphics.Bitmap.createBitmap(finalWidth, finalHeight, android.graphics.Bitmap.Config.ARGB_8888)
                if (!isTransparent) {
                    bmp.eraseColor(backgroundColor)
                } else {
                    bmp.eraseColor(android.graphics.Color.TRANSPARENT)
                }
                FileOutputStream(imageFile).use { output ->
                    bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output)
                }
                if (imageFile.exists()) {
                    thumbnailPath = imageFile.absolutePath
                }
                bmp.recycle()
            } catch (t: Throwable) {
                Logger.e("Error: ${t.message}", t)
                // If direct creation failed (e.g. OOM for extreme resolution), fallback to safe downscaled canvas
                try {
                    val safeW = finalWidth.coerceAtMost(2048)
                    val safeH = finalHeight.coerceAtMost(4096)
                    val bmp = android.graphics.Bitmap.createBitmap(safeW, safeH, android.graphics.Bitmap.Config.ARGB_8888)
                    if (!isTransparent) {
                        bmp.eraseColor(backgroundColor)
                    } else {
                        bmp.eraseColor(android.graphics.Color.TRANSPARENT)
                    }
                    FileOutputStream(imageFile).use { output ->
                        bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output)
                    }
                    if (imageFile.exists()) {
                        thumbnailPath = imageFile.absolutePath
                    }
                    bmp.recycle()
                    finalWidth = safeW
                    finalHeight = safeH
                } catch (t2: Throwable) {
                    Logger.e("Error: ${t2.message}", t2)
                }
            }
        }

        val entity = ProjectEntity(
            id = id,
            title = title,
            width = finalWidth,
            height = finalHeight,
            createdAt = now,
            updatedAt = now,
            thumbnailPath = thumbnailPath,
            isTransparent = isTransparent,
            folderId = folderId,
            layersJson = "[]"
        )
        projectDao.insertProject(entity)
        entity
    }

    /**
     * @return true bila tersimpan; false + log bila DB gagal (B19).
     * [CancellationException] dilempar ulang (bukan ditelan jadi `false`) agar
     * pembatalan autoSave tidak dilaporkan sebagai "gagal menyimpan ke database".
     */
    suspend fun saveProject(project: ProjectEntity): Boolean {
        return try {
            projectDao.updateProject(project.copy(updatedAt = System.currentTimeMillis()))
            true
        } catch (e: CancellationException) {
            // Pembatalan coroutine bukan kegagalan DB; biarkan propagasi.
            throw e
        } catch (e: Exception) {
            com.mochits.app.util.Logger.e("Gagal menyimpan proyek ${project.id}: ${e.message}", e)
            false
        }
    }

    /** Tulis bundel .mts proyek ke stream (F8). */
    suspend fun exportBundle(id: String, output: java.io.OutputStream): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val entity = projectDao.getProjectById(id) ?: return@withContext false
                ProjectBundle.exportTo(output, fileStore.projectDir(id), entity)
            } catch (t: Throwable) {
                com.mochits.app.util.Logger.e("Gagal ekspor bundel $id: ${t.message}", t)
                false
            }
        }

    /** Impor bundel .mts dari stream; @return entity baru atau null. */
    suspend fun importBundle(
        input: java.io.InputStream,
        folderId: String? = null
    ): ProjectEntity? =
        withContext(Dispatchers.IO) {
            ProjectBundle.importFrom(
                input,
                context.filesDir,
                readLayers = { json -> layerSerializer.deserialize(json) },
                writeLayers = { layers -> layerSerializer.serialize(layers) },
                insert = { entity -> projectDao.insertProject(entity.copy(folderId = folderId)) }
            )
        }

    // ---------- Folder virtual ----------

    /**
     * Buat folder baru. Nama dirapikan dan dibuat unik (case-insensitive):
     * nama yang sudah dipakai diberi akhiran " (2)", " (3)", dst.
     */
    suspend fun createFolder(name: String): ProjectFolderEntity = withContext(Dispatchers.IO) {
        val base = name.trim().ifBlank { "Folder" }.take(60)
        var candidate = base
        var attempt = 2
        while (projectDao.findFolderByName(candidate) != null) {
            candidate = "$base (${attempt})"
            attempt++
            if (attempt > 999) break
        }
        val now = System.currentTimeMillis()
        val folder = ProjectFolderEntity(
            id = UUID.randomUUID().toString(),
            name = candidate,
            createdAt = now,
            updatedAt = now
        )
        projectDao.insertFolder(folder)
        folder
    }

    suspend fun renameFolder(id: String, name: String): Boolean = withContext(Dispatchers.IO) {
        val folder = projectDao.getFolderById(id) ?: return@withContext false
        val clean = name.trim().take(60)
        if (clean.isEmpty()) return@withContext false
        projectDao.updateFolder(folder.copy(name = clean, updatedAt = System.currentTimeMillis()))
        true
    }

    /** Hapus folder; proyek di dalamnya dipindah ke "Tanpa folder" (tidak dihapus). */
    suspend fun deleteFolder(id: String): Boolean = withContext(Dispatchers.IO) {
        val folder = projectDao.getFolderById(id) ?: return@withContext false
        projectDao.clearFolder(folder.id)
        projectDao.deleteFolder(folder)
        true
    }

    suspend fun moveProjectToFolder(projectId: String, folderId: String?) {
        withContext(Dispatchers.IO) {
            projectDao.setProjectFolder(projectId, folderId)
        }
    }

    suspend fun deleteProject(id: String) {
        withContext(Dispatchers.IO) {
            try {
                val projectDir = fileStore.projectDir(id)
                if (projectDir.exists()) {
                    projectDir.deleteRecursively()
                }
            } catch (e: Exception) {
                // Ignore file deletion error
            }
            try {
                projectDao.deleteProjectById(id)
            } catch (e: Exception) {
                // Handle database deletion error safely
            }
        }
    }
}
