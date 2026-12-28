package dev.landen.env.looks

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import dev.landen.env.modes.Mode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/** What sits behind Home while a mode is on. */
enum class Backdrop(val title: String, val blurb: String) {
    Wallpaper("Wallpaper", "Your wallpaper on Home, dark space around the other rooms"),
    Tinted("Tinted", "Your wallpaper on Home, space tinted with the mode's color"),
    Gradient("Color", "Your wallpaper on Home, space glowing in the mode's color"),
    Photo("Photo", "A picture you pick, on Home only"),
    Album("Album", "Photos from an album you pick, one at random on Home"),
    Immich("Immich", "Photos you picked from your Immich album, one at random on Home"),
}

/**
 * How a mode looks: the backdrop behind Home, how dark it is, and (once the laptop command has been
 * run, see SystemLook) a gray screen and a quieter status bar. Kept in a small prefs file, not the database, so a
 * storage problem never changes how Home looks.
 */
data class ModeLook(
    val backdrop: Backdrop = Backdrop.Tinted,
    /** 0 = no shade, 0.8 = very dark. */
    val dim: Float = 0.3f,
    /** Turns the whole phone gray while this mode is on. Needs the laptop command. */
    val grayscale: Boolean = false,
    /** Hides most status bar icons while this mode is on (Samsung may ignore it). Needs the laptop command. */
    val quietStatusBar: Boolean = false,
    /** Album and Immich: how often the next photo comes up, in minutes. 0 = each time you come back to Home. */
    val albumEvery: Int = 15,
) {
    /** Home shows a picture of yours (one photo, or one of an album's) instead of the wallpaper. */
    val showsPicture: Boolean get() = movesOn || backdrop == Backdrop.Photo

    /** Another photo comes up every so often. */
    val movesOn: Boolean get() = backdrop == Backdrop.Album || backdrop == Backdrop.Immich

    companion object {
        /** The choices for how often an album moves on (minutes; 0 = each visit to Home). */
        val ALBUM_EVERY = listOf(0, 1, 5, 15, 60, 1440)
    }
}

object ModeLookCodec {
    fun encode(l: ModeLook): String = listOf(l.backdrop.name, "%.2f".format(java.util.Locale.US, l.dim), l.grayscale, l.quietStatusBar, l.albumEvery).joinToString("|")

    fun decode(s: String?): ModeLook? {
        val parts = s?.split('|') ?: return null
        if (parts.size < 2) return null
        val backdrop = Backdrop.entries.firstOrNull { it.name == parts[0] } ?: return null
        return ModeLook(
            backdrop = backdrop,
            dim = parts[1].toFloatOrNull()?.coerceIn(0f, 0.85f) ?: 0.3f,
            grayscale = parts.getOrNull(2) == "true",
            quietStatusBar = parts.getOrNull(3) == "true",
            albumEvery = parts.getOrNull(4)?.toIntOrNull()?.takeIf { it in ModeLook.ALBUM_EVERY } ?: 15,
        )
    }
}

class ModeLooksStore(private val context: Context, finder: FaceFinder = MlKitFaceFinder(context)) {
    companion object {
        /** Photos copied in for one album at most (a picked folder can hold any number). */
        const val MAX_ALBUM = 60

        /** Home has one background for every mode. It's kept under this id, which no mode ever has. */
        const val BACKGROUND = 0L

        /** The picture the other screens share, when it isn't Home's. */
        const val OTHERS = -1L

        /** The lock screen's own photo and album. What it shows is kept by LockScreen. */
        const val LOCK = -2L
    }

    private val prefs = context.getSharedPreferences("mode_looks", Context.MODE_PRIVATE)
    private val _looks = MutableStateFlow(readAll())
    val looks: StateFlow<Map<Long, ModeLook>> = _looks.asStateFlow()

    /** Bumped when a photo changes, so Home reloads it. */
    private val _photoVersion = MutableStateFlow(prefs.getInt("photo_version", 0))
    val photoVersion: StateFlow<Int> = _photoVersion.asStateFlow()

    /** Which screens besides Home show a picture. */
    private val _screens = MutableStateFlow(ScreenPictures.decode(prefs.getString("screens", null)) ?: ScreenPictures())
    val screens: StateFlow<ScreenPictures> = _screens.asStateFlow()

    fun setScreens(next: ScreenPictures) {
        prefs.edit { putString("screens", next.encode()) }
        _screens.value = next
    }

    /** The photos you picked for Home from Immich that are on the phone (see ImmichPhotos). */
    @Volatile var pickedForHome: () -> List<Uri> = { emptyList() }

    /** The photos that take turns under [id] with this look. Off the main thread. */
    fun takingTurns(id: Long, backdrop: Backdrop): List<Uri> = if (backdrop == Backdrop.Immich) pickedForHome() else albumPhotos(id)

    /** Reads photos, cut around the faces in them. */
    val photos = PhotoReader(context, finder)

    /** What's showing behind Home and the other screens. */
    val shown = ShownPictures(this)

    /** Pictures lately read from storage: what shows, what's next, and one or two for other screens. */
    private val ready = android.util.LruCache<String, Picture>(4)

    private fun readyKey(uri: Uri, width: Int, height: Int) = "$uri|${_photoVersion.value}|$width|$height"

    /** One of these, if it was read a moment ago. */
    fun readyPicture(uri: Uri, width: Int, height: Int): Picture? = ready.get(readyKey(uri, width, height))

    /** A picture ready to draw, cut to this size, and how bright it is. Off the main thread. */
    fun loadPicture(uri: Uri, width: Int, height: Int): Picture? = readyPicture(uri, width, height) ?: synchronized(ready) {
        readyPicture(uri, width, height) ?: photos.read(uri, width, height)?.also { ready.put(readyKey(uri, width, height), it) }
    }

    /** How big this phone's screen is, in pixels. */
    val screenSize: Pair<Int, Int> get() = runCatching {
        context.getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds.takeUnless { it.isEmpty }?.let { it.width() to it.height() }
    }.getOrNull() ?: context.resources.displayMetrics.let { it.widthPixels to it.heightPixels }

    fun get(modeId: Long): ModeLook = _looks.value[modeId] ?: ModeLook()

    /** The background behind Home, whatever mode is on. */
    val background: ModeLook get() = get(BACKGROUND)
    fun setBackground(look: ModeLook) = set(BACKGROUND, look.copy(grayscale = false, quietStatusBar = false))

    /** The other screens' own picture, and how much extra shade all of them get. */
    val others: ModeLook get() = _looks.value[OTHERS] ?: ModeLook(dim = 0f)

    fun set(modeId: Long, look: ModeLook) {
        prefs.edit { putString("look_$modeId", ModeLookCodec.encode(look)) }
        _looks.value = _looks.value + (modeId to look)
    }

    /** A deleted mode: its look, photo and album go too. */
    fun forget(modeId: Long, resolver: ContentResolver) {
        prefs.edit { remove("look_$modeId") }
        _looks.value = _looks.value - modeId
        photoFile(modeId).delete()
        deleteAlbum(modeId, resolver)
    }

    /**
     * Up to v0.1.5x every mode had a background of its own. This makes one of them everyone's: the
     * main mode's if it shows a picture, else the first mode's that does, else the main mode's color look.
     * The caller makes sure it happens once.
     */
    fun shareBackground(modes: List<Mode>) {
        val order = modes.sortedWith(compareByDescending<Mode> { it.isDefault }.thenBy { it.sortOrder })
        val saved = order.filter { it.id in _looks.value }
        val source = saved.firstOrNull { get(it.id).showsPicture && withoutMissingPicture(it.id, get(it.id)).showsPicture }
            ?: saved.firstOrNull { it.isDefault && !get(it.id).showsPicture }
            ?: return
        val look = get(source.id)
        movePictures(source.id, BACKGROUND)
        setBackground(look)
    }

    /** Hands a mode's photo and album over to another id. */
    fun movePictures(from: Long, to: Long) {
        if (from == to) return
        photoFile(from).takeIf { it.exists() }?.renameTo(photoFile(to))
        albumDir(from).takeIf { it.exists() }?.renameTo(albumDir(to))
        prefs.getString("album_$from", null)?.let { folder -> prefs.edit { putString("album_$to", folder); remove("album_$from") } }
        bumpPhoto()
    }

    /** The same photo or album for another place too. False when there's nothing to copy. */
    suspend fun copyPictures(from: Long, to: Long, backdrop: Backdrop, resolver: ContentResolver): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            when (backdrop) {
                Backdrop.Photo -> photoFile(from).copyTo(photoFile(to), overwrite = true)
                Backdrop.Album -> {
                    val folder = albumFolder(from)
                    if (folder != null) {
                        setAlbumFolder(to, folder, resolver)
                        return@runCatching true
                    }
                    val tmp = File(albumDir(to).parentFile, albumDir(to).name + ".new").apply { deleteRecursively() }
                    if (!albumDir(from).copyRecursively(tmp)) return@runCatching false
                    albumDir(to).deleteRecursively()
                    if (!tmp.renameTo(albumDir(to))) return@runCatching false
                    releaseFolder(to, resolver)
                }
                else -> return@runCatching false
            }
            bumpPhoto()
            true
        }.getOrDefault(false)
    }

    /** A photo or album look without its picture falls back to the plain tint. */
    fun withoutMissingPicture(modeId: Long, look: ModeLook): ModeLook = when {
        look.backdrop == Backdrop.Photo && !photoFile(modeId).exists() -> look.copy(backdrop = Backdrop.Tinted)
        look.backdrop == Backdrop.Album && !hasAlbum(modeId) -> look.copy(backdrop = Backdrop.Tinted)
        look.backdrop == Backdrop.Immich && pickedForHome().isEmpty() -> look.copy(backdrop = Backdrop.Tinted)
        else -> look
    }

    /** Turns gray on for the wind-down mode, whatever else its look is. The caller makes sure this happens once. */
    fun grayWindDown(modes: List<Mode>) {
        modes.filter { m -> m.name.filter { it.isLetter() }.equals("winddown", ignoreCase = true) }
            .forEach { set(it.id, get(it.id).copy(grayscale = true)) }
    }

    private fun readAll(): Map<Long, ModeLook> = prefs.all.mapNotNull { (k, v) ->
        val id = k.removePrefix("look_").takeIf { k.startsWith("look_") }?.toLongOrNull() ?: return@mapNotNull null
        ModeLookCodec.decode(v as? String)?.let { id to it }
    }.toMap()

    fun photoFile(modeId: Long): File = File(File(context.filesDir, "looks"), "mode-$modeId.jpg")

    /** Copies a picked image in, scaled down to screen size. Returns false if it couldn't be read. */
    suspend fun savePhoto(modeId: Long, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val file = photoFile(modeId)
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            if (!copyScaled(uri, tmp)) return@runCatching false
            tmp.renameTo(file)
            bumpPhoto()
            true
        }.getOrDefault(false)
    }

    fun deletePhoto(modeId: Long) {
        runCatching { photoFile(modeId).delete() }
        bumpPhoto()
    }

    // --- Album: a folder you picked (Samsung Gallery albums are folders), or photos copied in ---

    /** A picked album folder (Android keeps access to it for Phone Env). */
    fun albumFolder(modeId: Long): Uri? = prefs.getString("album_$modeId", null)?.let { runCatching { Uri.parse(it) }.getOrNull() }

    fun albumDir(modeId: Long): File = File(File(context.filesDir, "looks"), "album-$modeId")

    /** Uses a folder as this mode's album (and forgets copied photos). */
    fun setAlbumFolder(modeId: Long, tree: Uri, resolver: ContentResolver) {
        runCatching { resolver.takePersistableUriPermission(tree, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        prefs.edit { putString("album_$modeId", tree.toString()) }
        albumDir(modeId).deleteRecursively()
        bumpPhoto()
    }

    /** Copies picked photos in as this mode's album (up to [MAX_ALBUM]), scaled to screen size. Returns how many worked. */
    suspend fun saveAlbumPhotos(modeId: Long, uris: List<Uri>, resolver: ContentResolver): Int = withContext(Dispatchers.IO) {
        val dir = albumDir(modeId)
        val tmp = File(dir.parentFile, dir.name + ".new").apply { deleteRecursively(); mkdirs() }
        var n = 0
        for (uri in uris.take(MAX_ALBUM)) {
            if (copyScaled(uri, File(tmp, "%03d.jpg".format(n)))) n++
        }
        if (n == 0) { tmp.deleteRecursively(); return@withContext 0 }
        dir.deleteRecursively()
        tmp.renameTo(dir)
        releaseFolder(modeId, resolver)
        bumpPhoto()
        n
    }

    fun deleteAlbum(modeId: Long, resolver: ContentResolver) {
        albumDir(modeId).deleteRecursively()
        releaseFolder(modeId, resolver)
        bumpPhoto()
    }

    private fun releaseFolder(modeId: Long, resolver: ContentResolver) {
        val tree = albumFolder(modeId) ?: return
        prefs.edit { remove("album_$modeId") }
        // Another mode may use the same folder.
        val shared = prefs.all.any { (k, v) -> k.startsWith("album_") && v == tree.toString() }
        if (!shared) runCatching { resolver.releasePersistableUriPermission(tree, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    /** True when this mode has an album (a folder, or copied photos). */
    fun hasAlbum(modeId: Long): Boolean = albumFolder(modeId) != null || (albumDir(modeId).list()?.isNotEmpty() == true)

    /** The album's photos, in order. Off the main thread: a folder is read each time, so new photos show up. */
    fun albumPhotos(modeId: Long): List<Uri> {
        val tree = albumFolder(modeId)
        if (tree != null) return runCatching {
            val docId = android.provider.DocumentsContract.getTreeDocumentId(tree)
            val children = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            val out = ArrayList<Pair<String, Uri>>()
            context.contentResolver.query(
                children,
                arrayOf(
                    android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,
                    android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                ),
                null, null, null,
            )?.use { c ->
                while (c.moveToNext() && out.size < 500) {
                    val mime = c.getString(1) ?: continue
                    if (!mime.startsWith("image/")) continue
                    out += (c.getString(2) ?: "") to android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
                }
            }
            out.sortedBy { it.first.lowercase() }.map { it.second }
        }.getOrDefault(emptyList())
        return albumDir(modeId).listFiles()?.filter { it.extension == "jpg" }?.sortedBy { it.name }?.map { Uri.fromFile(it) }.orEmpty()
    }

    private fun copyScaled(uri: Uri, file: File): Boolean = screenSize.let { (w, h) -> photos.copy(uri, file, w, h) }

    /** Other photos can show now, so whatever is up is worked out again. */
    fun photosChanged() = bumpPhoto()

    @Synchronized
    private fun bumpPhoto() {
        val next = _photoVersion.value + 1
        prefs.edit { putInt("photo_version", next) }
        _photoVersion.value = next
    }
}
