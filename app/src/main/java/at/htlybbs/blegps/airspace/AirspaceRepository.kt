package at.htlybbs.blegps.airspace

import android.content.Context
import at.htlybbs.blegps.navigation.Http
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter

data class AirspaceData(
    val airspaces: List<Airspace> = emptyList(),
    val dataDate: LocalDate? = null,     // Stand der Daten (Download-Tag)
    val builtIn: Boolean = true,         // true = mit der App ausgelieferter Stand
    val updating: Boolean = false,
    val error: String? = null,
) {
    val dateText: String get() = dataDate?.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")) ?: "unbekannt"
}

/**
 * Luftraumdaten von openAIP (Lizenz CC BY-NC 4.0) für Österreich und die Nachbarländer.
 * Die App enthält einen Stand (assets/airspace), damit Warnungen auch ohne Internet funktionieren; aktuelle Daten
 * werden heruntergeladen und im App-Speicher abgelegt. Eine Instanz pro Prozess (Oberfläche und Service teilen sie).
 */
class AirspaceRepository private constructor(private val context: Context) {

    private val dir = File(context.filesDir, "airspace")
    private val _data = MutableStateFlow(AirspaceData())
    val data: StateFlow<AirspaceData> = _data.asStateFlow()
    private val mutex = Mutex()
    private val updateMutex = Mutex()
    private var loaded = false

    /** Lädt die Daten einmalig (heruntergeladener Stand, sonst der eingebaute). */
    suspend fun load() = mutex.withLock {
        if (loaded) return@withLock
        val downloaded = downloadedDate()
        val fromFiles = downloaded?.let {
            withContext(Dispatchers.Default) { runCatching { COUNTRIES.flatMap { OpenAipParser.parse(File(dir, file(it)).readText()) } } }
        }
        if (fromFiles?.isSuccess == true) {
            loaded = true
            _data.value = AirspaceData(fromFiles.getOrThrow(), downloaded, builtIn = false)
            return@withLock
        }
        // Heruntergeladener Stand fehlt oder ist beschädigt: eingebauten Stand verwenden (nie ganz ohne Lufträume)
        if (fromFiles != null) withContext(Dispatchers.IO) { File(dir, STAMP).delete() }
        val builtIn = withContext(Dispatchers.Default) {
            runCatching {
                COUNTRIES.flatMap { c -> OpenAipParser.parse(context.assets.open("airspace/${file(c)}").bufferedReader().use { it.readText() }) }
            }
        }
        builtIn.onSuccess { list ->
            loaded = true
            _data.value = AirspaceData(
                list, builtInDate(), builtIn = true,
                error = fromFiles?.let { "Heruntergeladene Luftraumdaten beschädigt – eingebauter Stand wird verwendet" },
            )
        }.onFailure { e ->
            _data.update { it.copy(error = "Luftraumdaten konnten nicht gelesen werden: ${e.message}") }
        }
    }

    /** Aktualisiert, wenn der Stand älter als [maxAgeDays] ist. @return Fehlermeldung oder null */
    suspend fun updateIfOld(maxAgeDays: Long = 7): String? {
        load()
        val date = _data.value.dataDate
        return if (date == null || date.isBefore(LocalDate.now().minusDays(maxAgeDays))) update() else null
    }

    /**
     * Lädt alle Länder neu herunter. Erst wenn alle Dateien vollständig geladen und lesbar sind, werden sie gespeichert
     * (je Datei: temporär schreiben, auf den Datenträger zwingen, dann atomar ersetzen) und übernommen.
     */
    suspend fun update(): String? = updateMutex.withLock {
        _data.update { it.copy(updating = true, error = null) }
        val error = try {
            val texts = COUNTRIES.associateWith { Http.getUnthrottled(URL.format(it)) }
            val parsed = withContext(Dispatchers.Default) { texts.values.flatMap { OpenAipParser.parse(it) } }
            if (parsed.isEmpty()) throw IOException("keine Lufträume in den Daten")
            withContext(Dispatchers.IO) {
                dir.mkdirs()
                File(dir, STAMP).delete()   // während des Ersetzens gilt der Stand als unvollständig
                texts.forEach { (c, text) -> writeAtomically(File(dir, file(c)), text) }
                writeAtomically(File(dir, STAMP), LocalDate.now().toString())
            }
            mutex.withLock {
                loaded = true
                _data.value = AirspaceData(parsed, LocalDate.now(), builtIn = false)
            }
            null
        } catch (e: CancellationException) {
            _data.update { it.copy(updating = false) }
            throw e
        } catch (e: IOException) {
            "Aktualisierung fehlgeschlagen (${e.message}) – es gilt weiter der Stand vom ${_data.value.dateText}"
        } catch (e: Exception) {
            "Aktualisierung fehlgeschlagen: ${e.message} – es gilt weiter der Stand vom ${_data.value.dateText}"
        }
        _data.update { it.copy(updating = false, error = error) }
        error
    }

    private fun writeAtomically(target: File, text: String) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        java.io.FileOutputStream(tmp).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        if (!tmp.renameTo(target)) throw IOException("${target.name} konnte nicht gespeichert werden")
    }

    private fun downloadedDate(): LocalDate? {
        val stamp = File(dir, STAMP)
        if (!stamp.exists() || COUNTRIES.any { !File(dir, file(it)).exists() }) return null
        return runCatching { LocalDate.parse(stamp.readText().trim()) }.getOrNull()
    }

    private fun builtInDate(): LocalDate? = runCatching {
        LocalDate.parse(context.assets.open("airspace/stand.txt").bufferedReader().use { it.readText().trim() })
    }.getOrNull()

    companion object {
        /** Österreich und alle Nachbarländer; geladen wird nur die Region Ostalpen (siehe OpenAipParser.REGION_*). */
        val COUNTRIES = listOf("at", "de", "ch", "it", "si", "cz", "sk", "hu")
        private const val URL = "https://storage.openaip.net/openaip-system-exports/%s_asp.geojson"
        private const val STAMP = "stand.txt"
        const val ATTRIBUTION = "Luftraumdaten: openAIP (openaip.net), Lizenz CC BY-NC 4.0"

        private fun file(country: String) = "${country}_asp.geojson"

        @Volatile
        private var instance: AirspaceRepository? = null

        fun get(context: Context): AirspaceRepository = instance ?: synchronized(this) {
            instance ?: AirspaceRepository(context.applicationContext).also { instance = it }
        }
    }
}
