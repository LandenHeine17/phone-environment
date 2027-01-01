package dev.landen.env.immich

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Log
import android.util.LruCache
import androidx.core.content.edit
import dev.landen.env.looks.ModeLooksStore
import dev.landen.env.looks.Picture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

/** Where a photo can show. */
enum class Place(val title: String) { Home("Home"), Lock("Lock screen") }

data class ImmichState(
    val address: String? = null,
    val albumId: String? = null,
    val albumName: String? = null,
    /** The album's photos, newest first, as of [syncedAt]. */
    val photos: List<String> = emptyList(),
    /** What you picked. A photo that left the album stays picked here, but doesn't show unless it comes back. */
    val home: Set<String> = emptySet(),
    val lock: Set<String> = emptySet(),
    val syncedAt: Long = 0,
    /** The key may not download whole photos, so these are Immich's smaller copies. */
    val soft: Boolean = false,
    val syncing: Boolean = false,
    /** Picked photos still on their way. */
    val getting: Int = 0,
    /** Picked photos that didn't get here (no connection, say). Nothing tries again until you pick or sync. */
    val waiting: Int = 0,
    val problem: String? = null,
    /** What kind of problem that is, when Immich itself was the trouble. */
    val trouble: ImmichError.Kind? = null,
    /** When [trouble] happened. */
    val troubleAt: Long = 0,
) {
    val connected: Boolean get() = address != null
    fun picks(place: Place): Set<String> = if (place == Place.Home) home else lock

    /** Picked for [place] and still in the album, in the album's order. */
    fun showing(place: Place): List<String> = picks(place).let { p -> photos.filter { it in p } }
}

/**
 * An album on your Immich server, read when you choose it or tap Sync now, and which of its photos you picked for Home and for the
 * lock screen. Only picked photos are copied to the phone (scaled to the screen), so they show with no
 * connection too. Immich is only ever read. Nothing of it is in the database, a backup or a log.
 */
class ImmichPhotos(context: Context, private val looks: ModeLooksStore, private val scope: CoroutineScope, private val safe: KeySafe = PhoneKeySafe()) {
    private val prefs = context.getSharedPreferences("immich", Context.MODE_PRIVATE)
    private val list = File(context.filesDir, "immich-album.txt")
    private val dir = File(File(context.filesDir, "looks"), "immich")
    private val cache = File(context.cacheDir, "immich")

    private val _state = MutableStateFlow(readState())
    val state: StateFlow<ImmichState> = _state.asStateFlow()

    /** Told when the photos that can show have changed, a moment after the last change. */
    @Volatile var onChanged: () -> Unit = {}

    private val busy = Mutex()
    private val wanted = Channel<Unit>(Channel.CONFLATED)
    /** What could show the last time [onChanged] was told. */
    private var announced: Pair<List<Uri>, List<Uri>>? = null

    init {
        scope.launch(Dispatchers.IO) {
            busy.withLock { announced = ready(Place.Home) to ready(Place.Lock) }
            for (x in wanted) {
                delay(700) // you're probably still tapping
                busy.withLock { runCatching { fetchPicked() }.onFailure { noted(it) } }
            }
        }
    }

    // --- Connecting ---

    /** Finds Immich at the address you typed and checks the key. Returns what went wrong, or null. */
    suspend fun connect(typed: String, key: String): String? = withContext(Dispatchers.IO) {
        val urls = when (val a = ImmichAddress.read(typed)) {
            is ImmichAddress.Typed.Wrong -> return@withContext a.why
            is ImmichAddress.Typed.Try -> a.urls
        }
        if (!KEY.matches(key.trim())) return@withContext "That doesn't look like an API key. Copy the whole key from Immich."
        try {
            val (url, version) = ImmichClient.find(urls)
            ImmichClient(url, key.trim()).albums(version)
            busy.withLock {
                val locked = safe.lock(key.trim())
                if (_state.value.soft) dir.deleteRecursively() // this key may get the full ones
                prefs.edit { putString("address", url); putString("key", locked); remove("soft"); remove("trouble") }
                _state.update { it.copy(address = url, soft = false, problem = null, trouble = null) }
            }
            null
        } catch (e: ImmichError) {
            e.text
        } catch (e: Exception) {
            Log.w(TAG, "connect: ${e.javaClass.simpleName}")
            "Your phone couldn't store the key safely. Try again."
        }
    }

    /** Forgets the address, the key, the picks and the copied photos. */
    suspend fun disconnect() = withContext(Dispatchers.IO) {
        busy.withLock {
            prefs.edit(commit = true) { clear() }
            list.delete()
            dir.deleteRecursively()
            cache.deleteRecursively()
            small.evictAll()
            _state.value = ImmichState()
        }
        onChanged()
    }

    private fun client(): ImmichClient {
        val address = prefs.getString("address", null) ?: throw ImmichError(ImmichError.Kind.NoAnswer)
        return ImmichClient(address, prefs.getString("key", null)?.let { safe.unlock(it) } ?: throw ImmichError(ImmichError.Kind.Key))
    }

    /** Your albums, or what went wrong. */
    suspend fun albums(): Result<List<ImmichAlbum>> = withContext(Dispatchers.IO) {
        runCatching { client().let { it.albums(version(it)) } }
    }

    private fun version(c: ImmichClient) = c.version()

    // --- The album ---

    suspend fun useAlbum(album: ImmichAlbum) {
        busy.withLock {
            if (album.id != _state.value.albumId) {
                prefs.edit { putString("album", album.id); putString("album_name", album.name); remove("synced"); remove("trouble") }
                list.delete()
                _state.update { it.copy(albumId = album.id, albumName = album.name, photos = emptyList(), syncedAt = 0, problem = null, trouble = null) }
            }
        }
        sync()
    }

    /** Reads the album again and gets picked photos that aren't here yet. Only ever because you asked. */
    suspend fun sync() = withContext(Dispatchers.IO) {
        busy.withLock {
            val s = _state.value
            val album = s.albumId ?: return@withLock
            _state.update { it.copy(syncing = true) }
            try {
                val c = client()
                val v = version(c)
                val photos = c.photos(album, v)
                val name = runCatching { c.albums(v).firstOrNull { it.id == album }?.name }.getOrNull() ?: s.albumName
                val now = System.currentTimeMillis()
                list.writeText(photos.joinToString("\n"))
                prefs.edit { putLong("synced", now); putString("album_name", name); remove("trouble") }
                _state.update { it.copy(photos = photos, albumName = name, syncedAt = now, problem = null, trouble = null) }
                tidy()
                fetchPicked()
            } catch (e: Exception) {
                noted(e)
            } finally {
                _state.update { it.copy(syncing = false, getting = 0) }
            }
        }
    }

    private fun noted(e: Throwable) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        Log.w(TAG, "sync: ${(e as? ImmichError)?.kind ?: e.javaClass.simpleName}")
        val kind = (e as? ImmichError)?.kind
        val now = System.currentTimeMillis()
        prefs.edit { if (kind == null) remove("trouble") else { putString("trouble", kind.name); putLong("trouble_at", now) } }
        _state.update { it.copy(getting = 0, problem = (e as? ImmichError)?.text ?: "Something went wrong getting your photos. Try again.", trouble = kind, troubleAt = now) }
    }

    // --- Picking ---

    fun pick(id: String, place: Place, on: Boolean) = picked(place, _state.value.picks(place).let { if (on) it + id else it - id })

    /** What's picked for [from] is picked for [to] too, and nothing else is. */
    fun pickTheSame(from: Place, to: Place) = picked(to, _state.value.picks(from))

    private fun picked(place: Place, next: Set<String>) {
        prefs.edit { putString(place.name, next.joinToString(",")) }
        _state.update { if (place == Place.Home) it.copy(home = next) else it.copy(lock = next) }
        wanted.trySend(Unit)
    }

    /** The copies on the phone of what's picked for [place], in the album's order. */
    fun ready(place: Place): List<Uri> = _state.value.showing(place).map { copy(it) }.filter { it.exists() }.map { Uri.fromFile(it) }

    private fun copy(id: String) = File(dir, "$id.jpg")

    private fun tidy() {
        val keep = _state.value.let { s -> (s.showing(Place.Home) + s.showing(Place.Lock)).toSet() }
        dir.listFiles()?.forEach { if (it.nameWithoutExtension !in keep) it.delete() }
    }

    /** Gets the picked photos that aren't on the phone yet, then says what can show. Holding [busy]. */
    private fun fetchPicked() {
        val failed = HashSet<String>()
        fun missing() = _state.value.let { s -> (s.showing(Place.Home) + s.showing(Place.Lock)).distinct() }.filter { it !in failed && !copy(it).exists() }
        try {
            var c: ImmichClient? = null
            while (true) {
                val left = missing()
                _state.update { it.copy(getting = left.size) }
                val id = left.firstOrNull() ?: break
                val first = Place.entries.any { ready(it).isEmpty() }
                if (!fetch(c ?: client().also { c = it }, id)) failed += id else if (first) announce()
            }
            if (failed.isNotEmpty()) _state.update { it.copy(problem = if (failed.size == 1) "One photo couldn't be read, so it's left out." else "${failed.size} photos couldn't be read, so they're left out.") }
        } finally {
            _state.update { it.copy(getting = 0, waiting = missing().size) }
            announce()
        }
        // Looked at for faces now, so the lock screen's change is quick while the phone wants to sleep.
        val fresh = Place.entries.flatMap { ready(it) }.distinct().filterNot { looks.photos.knows(it) }
        for (uri in fresh) looks.photos.facesIn(uri)
        if (fresh.isNotEmpty()) looks.photos.rest()
    }

    private fun announce() {
        val now = ready(Place.Home) to ready(Place.Lock)
        if (now == announced) return
        announced = now
        onChanged()
    }

    /** False when this one can't be read. Throws when Immich can't be reached at all. */
    private fun fetch(c: ImmichClient, id: String): Boolean {
        val from = File(cache, "whole-$id")
        try {
            try {
                c.original(id, from)
                if (keep(from, id)) return true // a raw file, say, which Android can't open
            } catch (e: ImmichError) {
                when {
                    e.kind == ImmichError.Kind.Permission && e.detail == "asset.download" -> {
                        prefs.edit { putBoolean("soft", true) }
                        _state.update { it.copy(soft = true) }
                    }
                    e.kind != ImmichError.Kind.Server -> throw e
                }
            }
            return try {
                c.small(id, ImmichClient.Size.Screen, from)
                keep(from, id)
            } catch (e: ImmichError) {
                if (e.kind == ImmichError.Kind.Server) false else throw e
            }
        } finally {
            from.delete()
        }
    }

    private fun keep(from: File, id: String): Boolean {
        dir.mkdirs()
        val part = File(dir, "$id.part")
        val (w, h) = looks.screenSize
        return (looks.photos.copy(Uri.fromFile(from), part, minOf(w, h), maxOf(w, h)) && part.renameTo(copy(id))).also { part.delete() }
    }

    // --- For the picker ---

    private val small = LruCache<String, Bitmap>(150)
    private val few = Semaphore(6)

    fun smallNow(id: String): Bitmap? = small.get(id)

    /** A small copy for the picker: kept in the cache, so the picker opens fast the next time. */
    suspend fun small(id: String): Bitmap? = small.get(id) ?: withContext(Dispatchers.IO) {
        few.withPermit {
            runCatching {
                val file = File(cache, "small-$id")
                if (!file.exists()) client().small(id, ImmichClient.Size.Small, file)
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)).also { small.put(id, it) }
            }.getOrNull()
        }
    }

    /** The photo as the screen would show it, cut around the faces. */
    suspend fun preview(id: String): Picture? = withContext(Dispatchers.IO) {
        runCatching {
            val here = copy(id)
            val file = if (here.exists()) here else File(cache, "screen-$id").also { if (!it.exists()) client().small(id, ImmichClient.Size.Screen, it) }
            val (w, h) = looks.screenSize
            looks.photos.read(Uri.fromFile(file), minOf(w, h), maxOf(w, h))
        }.getOrNull()
    }

    private fun readState(): ImmichState {
        fun picks(p: Place) = prefs.getString(p.name, null).orEmpty().split(',').filter { it.isNotEmpty() }.toSet()
        return ImmichState(
            address = prefs.getString("address", null),
            albumId = prefs.getString("album", null),
            albumName = prefs.getString("album_name", null),
            photos = runCatching { list.readLines().filter { it.isNotBlank() } }.getOrDefault(emptyList()),
            home = picks(Place.Home),
            lock = picks(Place.Lock),
            syncedAt = prefs.getLong("synced", 0),
            soft = prefs.getBoolean("soft", false),
            trouble = ImmichError.Kind.entries.firstOrNull { it.name == prefs.getString("trouble", null) },
            troubleAt = prefs.getLong("trouble_at", 0),
        ).let { s -> s.copy(waiting = (s.showing(Place.Home) + s.showing(Place.Lock)).distinct().count { !copy(it).exists() }) }
    }

    private companion object {
        const val TAG = "EnvImmich"
        val KEY = Regex("[A-Za-z0-9_-]{16,200}")
    }
}
