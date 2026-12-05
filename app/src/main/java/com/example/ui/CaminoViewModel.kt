package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.gpx.GpxParser
import com.example.data.model.AccommodationEntity
import com.example.data.model.AgendaItem
import com.example.data.model.AttachedFile
import com.example.data.model.CaminoEntity
import com.example.data.model.RoomPriceOption
import com.example.data.model.StageEntity
import com.example.data.model.VivenciaItem
import com.example.data.pdf.PdfExporter
import com.example.data.repository.CaminoRepository
import com.example.data.repository.CaminoStats
import com.example.ui.settings.AppStrings
import com.example.ui.settings.LanguageMode
import com.example.ui.settings.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Locale

enum class MainTab {
    CAMINOS,
    STAGES,
    MAP,
    STATS,
    SETTINGS,
    HELP
}

sealed interface NavigationDestination {
    object CaminoList : NavigationDestination
    data class CaminoDetail(val caminoId: Long, val initialTab: Int = 0) : NavigationDestination
    data class StageDetail(val stageId: Long) : NavigationDestination
}

data class PendingStageDateUpdate(
    val stageId: Long,
    val newDate: String,
    val updatedStage: StageEntity
)

class CaminoViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = CaminoRepository(application.applicationContext)

    // Bottom Navigation Tabs
    private val _currentTab = MutableStateFlow(MainTab.CAMINOS)
    val currentTab: StateFlow<MainTab> = _currentTab.asStateFlow()

    // Dual Profile: Caminos vs Viajes
    private val _isTravelProfile = MutableStateFlow(false)
    val isTravelProfile: StateFlow<Boolean> = _isTravelProfile.asStateFlow()

    private var _lastSelectedCaminoId: Long? = null
    private var _lastSelectedTripId: Long? = null

    fun restoreLastSelectedForProfile(isTravel: Boolean) {
        val prefs = getApplication<Application>().getSharedPreferences("ultreia_prefs", android.content.Context.MODE_PRIVATE)
        val candidateList = caminos.value.filter { it.isTravelGuide == isTravel }
        val key = if (isTravel) "last_active_trip_id" else "last_active_camino_id"
        val inMemoryId = if (isTravel) _lastSelectedTripId else _lastSelectedCaminoId
        val savedId = inMemoryId ?: prefs.getLong(key, -1L).takeIf { it != -1L }

        val targetId = if (savedId != null && candidateList.any { it.id == savedId }) {
            savedId
        } else {
            candidateList.firstOrNull()?.id
        }

        if (targetId != null) {
            _selectedCaminoId.value = targetId
            _selectedStageId.value = null
            _currentDestination.value = NavigationDestination.CaminoDetail(targetId)
            _currentTab.value = MainTab.STAGES
            val editor = prefs.edit()
            editor.putLong("last_active_item_id", targetId)
            editor.putBoolean("last_active_is_travel", isTravel)
            if (isTravel) {
                _lastSelectedTripId = targetId
                editor.putLong("last_active_trip_id", targetId)
            } else {
                _lastSelectedCaminoId = targetId
                editor.putLong("last_active_camino_id", targetId)
            }
            editor.apply()
        } else {
            _selectedCaminoId.value = null
            _selectedStageId.value = null
            _currentDestination.value = NavigationDestination.CaminoList
            _currentTab.value = MainTab.CAMINOS
        }
    }

    fun toggleTravelProfile() {
        val newProfile = !_isTravelProfile.value
        _isTravelProfile.value = newProfile
        val prefs = getApplication<Application>().getSharedPreferences("ultreia_prefs", android.content.Context.MODE_PRIVATE)
        prefs.edit().putBoolean("last_active_is_travel", newProfile).apply()
        restoreLastSelectedForProfile(newProfile)
    }

    fun selectTab(tab: MainTab) {
        _currentTab.value = tab
        _selectedStageId.value = null
        if (_currentDestination.value is NavigationDestination.StageDetail) {
            val cid = _selectedCaminoId.value
            _currentDestination.value = if (cid != null) NavigationDestination.CaminoDetail(cid) else NavigationDestination.CaminoList
        }
        if ((tab == MainTab.STAGES || tab == MainTab.MAP || tab == MainTab.STATS) && _selectedCaminoId.value == null) {
            restoreLastSelectedForProfile(_isTravelProfile.value)
        }
    }

    fun selectCamino(caminoId: Long) {
        val target = caminos.value.firstOrNull { it.id == caminoId }
        val isTravel = target?.isTravelGuide ?: _isTravelProfile.value
        val prefs = getApplication<Application>().getSharedPreferences("ultreia_prefs", android.content.Context.MODE_PRIVATE)
        val editor = prefs.edit()
        editor.putLong("last_active_item_id", caminoId)
        editor.putBoolean("last_active_is_travel", isTravel)
        if (isTravel) {
            _lastSelectedTripId = caminoId
            editor.putLong("last_active_trip_id", caminoId)
        } else {
            _lastSelectedCaminoId = caminoId
            editor.putLong("last_active_camino_id", caminoId)
        }
        editor.apply()

        _isTravelProfile.value = isTravel
        _selectedCaminoId.value = caminoId
        _selectedStageId.value = null
        _currentDestination.value = NavigationDestination.CaminoDetail(caminoId)
        _currentTab.value = MainTab.STAGES
    }

    companion object {
        fun detectSystemLanguage(): LanguageMode {
            return try {
                val sysCode = Locale.getDefault().language.lowercase()
                LanguageMode.fromCode(sysCode)
            } catch (_: Exception) {
                LanguageMode.EN
            }
        }
    }

    // Settings: Theme & Language
    private val _themeMode = MutableStateFlow(ThemeMode.SYSTEM)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _languageMode = MutableStateFlow(detectSystemLanguage())
    val languageMode: StateFlow<LanguageMode> = _languageMode.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        val prefs = getApplication<Application>().getSharedPreferences("ultreia_prefs", android.content.Context.MODE_PRIVATE)
        prefs.edit().putString("saved_theme_mode", mode.name).apply()
    }

    fun setLanguageMode(mode: LanguageMode) {
        _languageMode.value = mode
        try {
            val locale = when (mode) {
                LanguageMode.ES -> Locale.forLanguageTag("es-ES")
                LanguageMode.EN -> Locale.forLanguageTag("en-US")
                LanguageMode.FR -> Locale.forLanguageTag("fr-FR")
                LanguageMode.IT -> Locale.forLanguageTag("it-IT")
                LanguageMode.DE -> Locale.forLanguageTag("de-DE")
                LanguageMode.NL -> Locale.forLanguageTag("nl-NL")
                LanguageMode.PL -> Locale.forLanguageTag("pl-PL")
                LanguageMode.ZH -> Locale.forLanguageTag("zh-CN")
                LanguageMode.KO -> Locale.forLanguageTag("ko-KR")
                LanguageMode.PT -> Locale.forLanguageTag("pt-PT")
            }
            Locale.setDefault(locale)
        } catch (_: Exception) {}
        val prefs = getApplication<Application>().getSharedPreferences("ultreia_prefs", android.content.Context.MODE_PRIVATE)
        prefs.edit().putString("saved_language_mode", mode.name).apply()
    }

    fun string(key: String, mode: LanguageMode? = null): String {
        return AppStrings.get(key, mode ?: _languageMode.value)
    }

    private val _isInitialLoadDone = MutableStateFlow(false)
    val isInitialLoadDone: StateFlow<Boolean> = _isInitialLoadDone.asStateFlow()

    init {
        viewModelScope.launch {
            val context = getApplication<Application>().applicationContext
            val prefs = context.getSharedPreferences("ultreia_prefs", android.content.Context.MODE_PRIVATE)
            if (!prefs.getBoolean("initial_clean_slate_done_v3", false)) {
                repository.clearAllData()
                prefs.edit().putBoolean("initial_clean_slate_done_v3", true).apply()
            }
            val savedTheme = prefs.getString("saved_theme_mode", null)
            if (savedTheme != null) {
                try { _themeMode.value = ThemeMode.valueOf(savedTheme) } catch (_: Exception) {}
            }
            val savedLang = prefs.getString("saved_language_mode", null)
            if (savedLang != null) {
                try {
                    _languageMode.value = LanguageMode.valueOf(savedLang)
                } catch (_: Exception) {
                    _languageMode.value = detectSystemLanguage()
                }
            } else {
                _languageMode.value = detectSystemLanguage()
            }

            val savedIsTravel = prefs.getBoolean("last_active_is_travel", false)
            _isTravelProfile.value = savedIsTravel

            // Auto-migración / actualización de nombre "Camino baztanes" / "Camino Baztanés" -> "Camino del Baztán"
            try {
                val allCams = repository.getAllCaminosOnce()
                allCams.forEach { c ->
                    if (c.title.equals("Camino Baztanés", ignoreCase = true) || c.title.equals("Camino baztanes", ignoreCase = true)) {
                        repository.updateCamino(c.copy(title = "Camino del Baztán"))
                    }
                }

                // Restaurar el último camino o viaje utilizado al iniciar la app
                if (allCams.isNotEmpty() && _selectedCaminoId.value == null) {
                    val savedItemId = prefs.getLong("last_active_item_id", -1L)
                    val savedTripId = prefs.getLong("last_active_trip_id", -1L)
                    val savedCaminoId = prefs.getLong("last_active_camino_id", -1L)

                    val target = if (savedIsTravel) {
                        allCams.firstOrNull { it.id == savedTripId }
                            ?: (if (savedItemId != -1L) allCams.firstOrNull { it.id == savedItemId && it.isTravelGuide } else null)
                            ?: allCams.firstOrNull { it.isTravelGuide }
                    } else {
                        allCams.firstOrNull { it.id == savedCaminoId }
                            ?: (if (savedItemId != -1L) allCams.firstOrNull { it.id == savedItemId && !it.isTravelGuide } else null)
                            ?: allCams.firstOrNull { !it.isTravelGuide }
                    }

                    if (target != null) {
                        _isTravelProfile.value = target.isTravelGuide
                        _selectedCaminoId.value = target.id
                        _selectedStageId.value = null
                        _currentDestination.value = NavigationDestination.CaminoDetail(target.id)
                        _currentTab.value = MainTab.STAGES
                        if (target.isTravelGuide) {
                            _lastSelectedTripId = target.id
                        } else {
                            _lastSelectedCaminoId = target.id
                        }
                    } else {
                        _isTravelProfile.value = savedIsTravel
                        _selectedCaminoId.value = null
                        _currentDestination.value = NavigationDestination.CaminoList
                        _currentTab.value = MainTab.CAMINOS
                    }
                }
            } catch (_: Exception) {}

            _isInitialLoadDone.value = true
        }
    }

    val caminos: StateFlow<List<CaminoEntity>> = repository.allCaminos
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private val _currentDestination = MutableStateFlow<NavigationDestination>(NavigationDestination.CaminoList)
    val currentDestination: StateFlow<NavigationDestination> = _currentDestination.asStateFlow()

    private val _selectedCaminoId = MutableStateFlow<Long?>(null)
    val selectedCaminoId: StateFlow<Long?> = _selectedCaminoId.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val selectedCamino: StateFlow<CaminoEntity?> = _selectedCaminoId
        .flatMapLatest { id ->
            if (id == null) flowOf(null)
            else repository.getCaminoById(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val stages: StateFlow<List<StageEntity>> = _selectedCaminoId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList())
            else repository.getStagesForCamino(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val caminoStats: StateFlow<CaminoStats> = stages
        .map { stageList -> repository.calculateStats(stageList) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            CaminoStats(0, 0, 0.0, 0.0, 0, 0, 0)
        )

    // Contador independiente para la vista de Itinerario por fechas (cuenta todas las etapas marcadas como completadas, incluyendo las de 0 km cuando están hechas, y descontándolas cuando no lo están)
    val itineraryStageCount: StateFlow<Pair<Int, Int>> = stages
        .map { stageList -> calculateItineraryProgress(stageList) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            Pair(0, 0)
        )

    fun calculateItineraryProgress(stageList: List<StageEntity>): Pair<Int, Int> {
        val completed = stageList.count { it.isCompleted }
        return Pair(completed, stageList.size)
    }

    val totalGlobalStats: StateFlow<CaminoStats> = combine(
        caminos,
        repository.allStages,
        _isTravelProfile
    ) { routeList, stageList, isTravel ->
        val allowedCaminoIds = routeList.filter { it.isTravelGuide == isTravel }.map { it.id }.toSet()
        repository.calculateStats(stageList.filter { it.caminoId in allowedCaminoIds })
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        CaminoStats(0, 0, 0.0, 0.0, 0, 0, 0)
    )

    val totalCaminosCount: StateFlow<Int> = caminos
        .map { list -> list.count { !it.isTravelGuide } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val totalTripsCount: StateFlow<Int> = caminos
        .map { list -> list.count { it.isTravelGuide } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val totalAllRoutesCount: StateFlow<Int> = combine(caminos, _isTravelProfile) { list, isTravel ->
        list.count { it.isTravelGuide == isTravel }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val totalAllStagesCount: StateFlow<Int> = combine(
        caminos,
        repository.allStages,
        _isTravelProfile
    ) { routeList, stageList, isTravel ->
        val allowedCaminoIds = routeList.filter { it.isTravelGuide == isTravel }.map { it.id }.toSet()
        stageList.count { it.caminoId in allowedCaminoIds && it.distanceKm > 0.0 }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val allStages: StateFlow<List<StageEntity>> = repository.allStages
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allAccommodations: StateFlow<List<AccommodationEntity>> = repository.allAccommodations
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Conflict state for import overwriting
    data class ConflictDialogState(
        val conflict: com.example.data.backup.ImportConflict,
        val parsedList: List<com.example.data.backup.ParsedCaminoData>,
        val remainingConflicts: List<com.example.data.backup.ImportConflict>,
        val acceptedOverwriteIds: Set<Long>
    )

    private val _conflictDialogState = MutableStateFlow<ConflictDialogState?>(null)
    val conflictDialogState: StateFlow<ConflictDialogState?> = _conflictDialogState.asStateFlow()

    fun resolveConflict(overwrite: Boolean) {
        val state = _conflictDialogState.value ?: return
        val newAccepted = if (overwrite) state.acceptedOverwriteIds + state.conflict.existingCamino.id else state.acceptedOverwriteIds
        if (state.remainingConflicts.isNotEmpty()) {
            _conflictDialogState.value = ConflictDialogState(
                conflict = state.remainingConflicts.first(),
                parsedList = state.parsedList,
                remainingConflicts = state.remainingConflicts.drop(1),
                acceptedOverwriteIds = newAccepted
            )
        } else {
            _conflictDialogState.value = null
            viewModelScope.launch {
                _isExportingPdf.value = true
                try {
                    val count = com.example.data.backup.BackupManager.applyImport(
                        state.parsedList,
                        newAccepted,
                        repository
                    )
                    _userMessage.value = "¡Importación completada! ($count rutas procesadas)"
                    val first = repository.getAllCaminosOnce().firstOrNull()
                    if (first != null) selectCamino(first.id)
                } catch (t: Throwable) {
                    t.printStackTrace()
                    _userMessage.value = "Error al aplicar importación: ${t.message}"
                } finally {
                    _isExportingPdf.value = false
                }
            }
        }
    }

    fun cancelAllConflicts() {
        _conflictDialogState.value = null
    }

    fun importFromUri(context: Context, uri: android.net.Uri) {
        viewModelScope.launch {
            _isExportingPdf.value = true
            try {
                val jsonString = com.example.data.backup.BackupManager.readJsonFromUri(context, uri)
                if (jsonString.isNullOrBlank()) {
                    _userMessage.value = "No se pudo leer el archivo o el ZIP no contiene datos válidos."
                    return@launch
                }
                val parsed = com.example.data.backup.BackupManager.parseJsonContent(jsonString)
                if (parsed.isEmpty()) {
                    _userMessage.value = "No se encontraron rutas válidas en el archivo importado."
                    return@launch
                }
                val conflicts = com.example.data.backup.BackupManager.findConflicts(parsed, repository)
                if (conflicts.isNotEmpty()) {
                    _conflictDialogState.value = ConflictDialogState(
                        conflict = conflicts.first(),
                        parsedList = parsed,
                        remainingConflicts = conflicts.drop(1),
                        acceptedOverwriteIds = emptySet()
                    )
                } else {
                    val count = com.example.data.backup.BackupManager.applyImport(parsed, emptySet(), repository)
                    _userMessage.value = "¡Importación completada con éxito! ($count rutas añadidas)"
                    val first = repository.getAllCaminosOnce().firstOrNull()
                    if (first != null) selectCamino(first.id)
                }
            } catch (t: Throwable) {
                t.printStackTrace()
                _userMessage.value = "Error al importar: ${t.message}"
            } finally {
                _isExportingPdf.value = false
            }
        }
    }

    fun addPredefinedCamino(route: com.example.data.sample.PredefinedRouteInfo) {
        viewModelScope.launch {
            val newId = com.example.data.sample.SampleData.createPredefinedCamino(route, repository, languageMode = _languageMode.value)
            selectCamino(newId)
            val locTitle = com.example.data.sample.PredefinedRoutesData.getLocalizedTitle(route.title, _languageMode.value)
            val msgFormat = AppStrings.get("camino_created_msg", _languageMode.value)
            _userMessage.value = msgFormat.replace("%s", locTitle)
        }
    }

    fun localizeStageTitle(title: String): String =
        com.example.data.sample.PredefinedRoutesData.getLocalizedStageTitle(title, _languageMode.value)

    fun localizeDifficulty(diff: String): String =
        com.example.data.sample.PredefinedRoutesData.getLocalizedDifficulty(diff, _languageMode.value)

    fun calculateAutoDifficulty(distanceKm: Double, elevationGainM: Int, elevationLossM: Int): String =
        repository.calculateAutoDifficulty(distanceKm, elevationGainM, elevationLossM)

    fun localizeNotes(notes: String?, origin: String = "", destination: String = ""): String =
        com.example.data.sample.PredefinedRoutesData.getLocalizedNotes(notes ?: "", _languageMode.value, origin, destination)

    fun localizeRouteTitle(title: String): String =
        com.example.data.sample.PredefinedRoutesData.getLocalizedTitle(title, _languageMode.value)

    fun localizeRouteSubtitle(subtitle: String): String =
        com.example.data.sample.PredefinedRoutesData.getLocalizedSubtitle(subtitle, _languageMode.value)

    fun exportZip(context: Context, caminoIds: List<Long>, isAll: Boolean, title: String) {
        viewModelScope.launch {
            _isExportingPdf.value = true
            try {
                val list = if (isAll) repository.getAllCaminosOnce() else caminoIds.mapNotNull { repository.getCaminoByIdOnce(it) }
                val fileName = if (isAll) {
                    "Ultreia_Rutas_Export.zip"
                } else if (list.size == 1) {
                    com.example.data.backup.BackupManager.getSanitizedFileName(list.first().title, list.first().isTravelGuide, "zip")
                } else {
                    "${com.example.data.backup.BackupManager.sanitizeForFileName(title)}.zip"
                }
                val file = com.example.data.backup.BackupManager.exportToZip(
                    context = context,
                    caminos = list,
                    zipFileName = fileName,
                    shareSubject = "Exportación: $title",
                    repository = repository
                )
                if (file != null) {
                    if (isAll) recordBackupCompleted()
                    _userMessage.value = "ZIP generado y listo para compartir"
                } else {
                    _userMessage.value = "Error al generar archivo ZIP"
                }
            } catch (t: Throwable) {
                _userMessage.value = "Error al exportar ZIP: ${t.message}"
            } finally {
                _isExportingPdf.value = false
            }
        }
    }

    fun exportGlobalBackup(context: Context, backupType: com.example.data.backup.GlobalBackupType) {
        viewModelScope.launch {
            _isExportingPdf.value = true
            try {
                val file = com.example.data.backup.BackupManager.exportGlobalBackupZip(context, backupType, repository)
                if (file != null) {
                    recordBackupCompleted()
                    _userMessage.value = "Copia de seguridad exportada correctamente"
                } else {
                    _userMessage.value = "Error al generar copia de seguridad"
                }
            } catch (t: Throwable) {
                _userMessage.value = "Error: ${t.message}"
            } finally {
                _isExportingPdf.value = false
            }
        }
    }

    fun exportAllBackupZip(context: Context) {
        exportGlobalBackup(context, com.example.data.backup.GlobalBackupType.COMPLETE_ALL)
    }

    // --- GOOGLE DRIVE CLOUD BACKUP ---
    private enum class PendingCloudAction { UPLOAD, IMPORT }
    private var pendingCloudAction: PendingCloudAction? = null
    private var cachedCloudAccessToken: String? = null

    private val _cloudEmail = MutableStateFlow<String?>(
        com.example.data.backup.GoogleDriveBackupManager.getSavedEmail(application.applicationContext)
    )
    val cloudEmail: StateFlow<String?> = _cloudEmail.asStateFlow()

    private val _cloudAuthIntentSender = MutableStateFlow<IntentSender?>(null)
    val cloudAuthIntentSender: StateFlow<IntentSender?> = _cloudAuthIntentSender.asStateFlow()

    private val _cloudBackups = MutableStateFlow<List<com.example.data.backup.CloudBackupFile>>(emptyList())
    val cloudBackups: StateFlow<List<com.example.data.backup.CloudBackupFile>> = _cloudBackups.asStateFlow()

    private val _showCloudBackupPicker = MutableStateFlow(false)
    val showCloudBackupPicker: StateFlow<Boolean> = _showCloudBackupPicker.asStateFlow()

    // --- 7-DAY BACKUP REMINDER ---
    private val backupPrefs by lazy {
        getApplication<Application>().getSharedPreferences("ultreia_backup_prefs", Context.MODE_PRIVATE)
    }

    private val _showBackupReminderDialog = MutableStateFlow(false)
    val showBackupReminderDialog: StateFlow<Boolean> = _showBackupReminderDialog.asStateFlow()

    private val _daysSinceLastBackup = MutableStateFlow(0)
    val daysSinceLastBackup: StateFlow<Int> = _daysSinceLastBackup.asStateFlow()

    fun recordBackupCompleted() {
        backupPrefs.edit()
            .putLong("last_backup_timestamp", System.currentTimeMillis())
            .remove("last_reminder_day")
            .apply()
        _showBackupReminderDialog.value = false
    }

    fun checkBackupReminderIfNeeded(hasRoutes: Boolean) {
        if (!hasRoutes) return
        val now = System.currentTimeMillis()
        val lastTs = backupPrefs.getLong("last_backup_timestamp", 0L)
        val referenceTs = if (lastTs > 0L) {
            lastTs
        } else {
            val firstUnbacked = backupPrefs.getLong("first_unbacked_seen_timestamp", 0L)
            if (firstUnbacked == 0L) {
                backupPrefs.edit().putLong("first_unbacked_seen_timestamp", now).apply()
                return
            }
            firstUnbacked
        }
        val sevenDaysMs = 7L * 24L * 60L * 60L * 1000L
        val elapsedMs = now - referenceTs
        if (elapsedMs >= sevenDaysMs) {
            val today = LocalDate.now().toString()
            val lastPromptDay = backupPrefs.getString("last_reminder_day", "")
            if (lastPromptDay != today) {
                _daysSinceLastBackup.value = (elapsedMs / (24L * 60L * 60L * 1000L)).toInt().coerceAtLeast(7)
                _showBackupReminderDialog.value = true
            }
        }
    }

    fun dismissBackupReminderForToday() {
        backupPrefs.edit().putString("last_reminder_day", LocalDate.now().toString()).apply()
        _showBackupReminderDialog.value = false
    }

    fun clearCloudAuthIntentSender() {
        _cloudAuthIntentSender.value = null
    }

    fun dismissCloudBackupPicker() {
        _showCloudBackupPicker.value = false
    }

    fun startCloudBackupUpload(context: Context) {
        viewModelScope.launch {
            pendingCloudAction = PendingCloudAction.UPLOAD
            _isExportingPdf.value = true
            when (val outcome = com.example.data.backup.GoogleDriveBackupManager.authorize(context)) {
                is com.example.data.backup.DriveAuthOutcome.NeedsResolution -> {
                    _isExportingPdf.value = false
                    _cloudAuthIntentSender.value = outcome.intentSender
                }
                is com.example.data.backup.DriveAuthOutcome.Authorized -> {
                    _cloudEmail.value = outcome.email
                    cachedCloudAccessToken = outcome.accessToken
                    performCloudUpload(context, outcome.accessToken)
                }
                is com.example.data.backup.DriveAuthOutcome.Error -> {
                    _isExportingPdf.value = false
                    _userMessage.value = outcome.message
                }
            }
        }
    }

    fun startCloudBackupImport(context: Context) {
        viewModelScope.launch {
            pendingCloudAction = PendingCloudAction.IMPORT
            _isExportingPdf.value = true
            when (val outcome = com.example.data.backup.GoogleDriveBackupManager.authorize(context)) {
                is com.example.data.backup.DriveAuthOutcome.NeedsResolution -> {
                    _isExportingPdf.value = false
                    _cloudAuthIntentSender.value = outcome.intentSender
                }
                is com.example.data.backup.DriveAuthOutcome.Authorized -> {
                    _cloudEmail.value = outcome.email
                    cachedCloudAccessToken = outcome.accessToken
                    performCloudListOrImport(context, outcome.accessToken)
                }
                is com.example.data.backup.DriveAuthOutcome.Error -> {
                    _isExportingPdf.value = false
                    _userMessage.value = outcome.message
                }
            }
        }
    }

    fun onCloudAuthResolutionResult(context: Context, data: Intent?) {
        _cloudAuthIntentSender.value = null
        viewModelScope.launch {
            _isExportingPdf.value = true
            when (val outcome = com.example.data.backup.GoogleDriveBackupManager.handleResolutionResult(context, data)) {
                is com.example.data.backup.DriveAuthOutcome.Authorized -> {
                    _cloudEmail.value = outcome.email
                    cachedCloudAccessToken = outcome.accessToken
                    when (pendingCloudAction) {
                        PendingCloudAction.UPLOAD -> performCloudUpload(context, outcome.accessToken)
                        PendingCloudAction.IMPORT -> performCloudListOrImport(context, outcome.accessToken)
                        null -> _isExportingPdf.value = false
                    }
                }
                is com.example.data.backup.DriveAuthOutcome.NeedsResolution -> {
                    _isExportingPdf.value = false
                    _cloudAuthIntentSender.value = outcome.intentSender
                }
                is com.example.data.backup.DriveAuthOutcome.Error -> {
                    _isExportingPdf.value = false
                    _userMessage.value = outcome.message
                }
            }
        }
    }

    private suspend fun performCloudUpload(context: Context, accessToken: String) {
        try {
            val allCaminos = repository.getAllCaminosOnce()
            if (allCaminos.isEmpty()) {
                _userMessage.value = "No hay rutas guardadas para subir a la nube."
                return
            }
            val dateSuffix = SimpleDateFormat("dd-MM-yy", Locale.US).format(java.util.Date())
            val fileName = "Ultreia - Completo_${dateSuffix}.zip"
            val zipFile = com.example.data.backup.BackupManager.createZipFile(
                context = context,
                caminos = allCaminos,
                zipFileName = fileName,
                repository = repository
            )
            if (zipFile == null) {
                _userMessage.value = "Error al generar la copia completa para la nube."
                return
            }
            val uploadResult = com.example.data.backup.GoogleDriveBackupManager.uploadBackupZip(accessToken, zipFile)
            uploadResult.onSuccess { uploadedName ->
                recordBackupCompleted()
                _userMessage.value = "Copia completa subida a Google Drive: $uploadedName"
            }.onFailure { err ->
                _userMessage.value = err.message ?: "Error al subir la copia a Google Drive"
            }
        } finally {
            _isExportingPdf.value = false
            pendingCloudAction = null
        }
    }

    private suspend fun performCloudListOrImport(context: Context, accessToken: String) {
        try {
            val listResult = com.example.data.backup.GoogleDriveBackupManager.listCloudBackups(accessToken)
            listResult.onSuccess { files ->
                if (files.isEmpty()) {
                    _userMessage.value = "No se encontraron copias de seguridad de Ultreia en tu Google Drive."
                } else if (files.size == 1) {
                    downloadAndImportCloudFile(context, accessToken, files.first())
                } else {
                    _cloudBackups.value = files
                    _showCloudBackupPicker.value = true
                }
            }.onFailure { err ->
                _userMessage.value = err.message ?: "Error al consultar las copias en Google Drive"
            }
        } finally {
            _isExportingPdf.value = false
            pendingCloudAction = null
        }
    }

    fun selectCloudBackupToImport(context: Context, cloudFile: com.example.data.backup.CloudBackupFile) {
        _showCloudBackupPicker.value = false
        viewModelScope.launch {
            _isExportingPdf.value = true
            try {
                val token = cachedCloudAccessToken
                if (token.isNullOrBlank()) {
                    when (val outcome = com.example.data.backup.GoogleDriveBackupManager.authorize(context)) {
                        is com.example.data.backup.DriveAuthOutcome.Authorized -> {
                            cachedCloudAccessToken = outcome.accessToken
                            downloadAndImportCloudFile(context, outcome.accessToken, cloudFile)
                        }
                        is com.example.data.backup.DriveAuthOutcome.NeedsResolution -> {
                            _cloudAuthIntentSender.value = outcome.intentSender
                        }
                        is com.example.data.backup.DriveAuthOutcome.Error -> {
                            _userMessage.value = outcome.message
                        }
                    }
                } else {
                    downloadAndImportCloudFile(context, token, cloudFile)
                }
            } finally {
                _isExportingPdf.value = false
            }
        }
    }

    private suspend fun downloadAndImportCloudFile(
        context: Context,
        accessToken: String,
        cloudFile: com.example.data.backup.CloudBackupFile
    ) {
        val destFile = java.io.File(java.io.File(context.cacheDir, "backups"), cloudFile.name)
        val dlResult = com.example.data.backup.GoogleDriveBackupManager.downloadBackupFile(
            accessToken = accessToken,
            fileId = cloudFile.id,
            destFile = destFile
        )
        dlResult.onSuccess { localFile ->
            importFromUri(context, Uri.fromFile(localFile))
        }.onFailure { err ->
            _userMessage.value = err.message ?: "Error al descargar la copia desde Google Drive"
        }
    }

    fun signOutCloud(context: Context) {
        viewModelScope.launch {
            com.example.data.backup.GoogleDriveBackupManager.signOut(context)
            cachedCloudAccessToken = null
            _cloudEmail.value = null
            _userMessage.value = "Sesión de Google Drive cerrada"
        }
    }

    // --- GROQ AI STAGE GUIDE (KEY + PASSCODE PROTECTED) ---
    private val _isGeneratingStageGuide = MutableStateFlow(false)
    val isGeneratingStageGuide: StateFlow<Boolean> = _isGeneratingStageGuide.asStateFlow()

    private val _remainingLimitedAiUses = MutableStateFlow(
        com.example.data.ai.AiSecurityManager.getRemainingLimitedUses(application.applicationContext)
    )
    val remainingLimitedAiUses: StateFlow<Int> = _remainingLimitedAiUses.asStateFlow()

    private val _hasGroqApiKeyConfigured = MutableStateFlow(
        com.example.data.ai.AiSecurityManager.hasGroqApiKey(application.applicationContext)
    )
    val hasGroqApiKeyConfigured: StateFlow<Boolean> = _hasGroqApiKeyConfigured.asStateFlow()

    fun refreshAiStatus() {
        val ctx = getApplication<Application>().applicationContext
        _remainingLimitedAiUses.value = com.example.data.ai.AiSecurityManager.getRemainingLimitedUses(ctx)
        _hasGroqApiKeyConfigured.value = com.example.data.ai.AiSecurityManager.hasGroqApiKey(ctx)
    }

    fun saveGroqApiKey(rawKey: String) {
        val ctx = getApplication<Application>().applicationContext
        val ok = com.example.data.ai.AiSecurityManager.saveGroqApiKey(ctx, rawKey)
        _hasGroqApiKeyConfigured.value = com.example.data.ai.AiSecurityManager.hasGroqApiKey(ctx)
        _userMessage.value = when {
            !ok -> "No se pudo cifrar la clave de Groq en este dispositivo."
            rawKey.trim().isBlank() -> "Clave de Groq eliminada."
            else -> "Clave de Groq guardada de forma segura."
        }
    }

    fun notifyMissingGroqKey() {
        _userMessage.value = "Configura primero tu clave API de Groq en Ajustes."
    }

    fun requestAiGeneration(
        stage: StageEntity,
        onNeedsPasscode: () -> Unit,
        onResult: (String) -> Unit
    ) {
        if (_isGeneratingStageGuide.value) return
        val ctx = getApplication<Application>().applicationContext
        if (!com.example.data.ai.AiSecurityManager.hasGroqApiKey(ctx)) {
            notifyMissingGroqKey()
            return
        }
        val storedTier = com.example.data.ai.AiSecurityManager.getStoredTier(ctx)
        val remaining = com.example.data.ai.AiSecurityManager.getRemainingLimitedUses(ctx)
        _remainingLimitedAiUses.value = remaining

        when (storedTier) {
            com.example.data.ai.StoredAiTier.UNLIMITED -> {
                launchAiGuideGeneration(stage, com.example.data.ai.AiPasscodeTier.UNLIMITED, onResult)
            }
            com.example.data.ai.StoredAiTier.LIMITED -> {
                if (remaining > 0) {
                    launchAiGuideGeneration(stage, com.example.data.ai.AiPasscodeTier.LIMITED, onResult)
                } else {
                    onNeedsPasscode()
                }
            }
            com.example.data.ai.StoredAiTier.NONE -> {
                onNeedsPasscode()
            }
        }
    }

    /**
     * Valida la clave de acceso y guarda el nivel autorizado para no volver a pedirla.
     * Devuelve null si arranca la generación, o un mensaje de error para mostrar en el diálogo.
     */
    fun submitAiPasscodeAndGenerate(
        stage: StageEntity,
        passcode: String,
        onResult: (String) -> Unit
    ): String? {
        if (_isGeneratingStageGuide.value) return null
        val ctx = getApplication<Application>().applicationContext
        if (!com.example.data.ai.AiSecurityManager.hasGroqApiKey(ctx)) {
            return "Configura primero tu clave API de Groq en Ajustes."
        }

        val tier = com.example.data.ai.AiSecurityManager.verifyPasscode(passcode)
        if (tier == com.example.data.ai.AiPasscodeTier.INVALID) {
            return "Contraseña incorrecta."
        }

        val remaining = com.example.data.ai.AiSecurityManager.getRemainingLimitedUses(ctx)
        _remainingLimitedAiUses.value = remaining
        if (tier == com.example.data.ai.AiPasscodeTier.LIMITED && remaining <= 0) {
            return "Has agotado los 3 usos diarios de la clave limitada. Se reiniciará a las 00:00."
        }

        com.example.data.ai.AiSecurityManager.saveStoredTier(
            ctx,
            if (tier == com.example.data.ai.AiPasscodeTier.UNLIMITED) {
                com.example.data.ai.StoredAiTier.UNLIMITED
            } else {
                com.example.data.ai.StoredAiTier.LIMITED
            }
        )
        launchAiGuideGeneration(stage, tier, onResult)
        return null
    }

    private fun launchAiGuideGeneration(
        stage: StageEntity,
        tier: com.example.data.ai.AiPasscodeTier,
        onResult: (String) -> Unit
    ) {
        val ctx = getApplication<Application>().applicationContext
        viewModelScope.launch {
            _isGeneratingStageGuide.value = true
            try {
                val caminoTitle = repository.getCaminoByIdOnce(stage.caminoId)?.title.orEmpty()
                val stageAccs = repository.getAccommodationsForStageOnce(stage.id)
                val result = com.example.data.ai.GroqGuideService.generateStageGuide(
                    stage = stage,
                    caminoTitle = caminoTitle,
                    accommodations = stageAccs,
                    context = ctx
                )
                result.onSuccess { guideText ->
                    if (tier == com.example.data.ai.AiPasscodeTier.LIMITED) {
                        val updatedRemaining = com.example.data.ai.AiSecurityManager.consumeLimitedUse(ctx)
                        _remainingLimitedAiUses.value = updatedRemaining
                        if (updatedRemaining == 0) {
                            _userMessage.value = "Has agotado tus 3 usos diarios con clave limitada. Se reiniciará a las 00:00."
                        }
                    }
                    onResult(guideText)
                }.onFailure { err ->
                    _userMessage.value = "No se pudo generar la guía: ${err.message ?: "Error desconocido"}"
                }
            } finally {
                _isGeneratingStageGuide.value = false
            }
        }
    }

    fun exportSingleCaminoJson(context: Context, caminoId: Long) {
        viewModelScope.launch {
            _isExportingPdf.value = true
            try {
                val file = com.example.data.backup.BackupManager.exportSingleCaminoJson(context, caminoId, repository)
                if (file != null) {
                    _userMessage.value = "Ruta exportada en formato JSON"
                } else {
                    _userMessage.value = "Error al exportar ruta"
                }
            } catch (t: Throwable) {
                _userMessage.value = "Error al exportar: ${t.message}"
            } finally {
                _isExportingPdf.value = false
            }
        }
    }

    private val _selectedStageId = MutableStateFlow<Long?>(null)
    val selectedStageId: StateFlow<Long?> = _selectedStageId.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val selectedStage: StateFlow<StageEntity?> = _selectedStageId
        .flatMapLatest { id ->
            if (id == null) flowOf(null)
            else repository.getStageById(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val stageAccommodations: StateFlow<List<AccommodationEntity>> = _selectedStageId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList())
            else repository.getAccommodationsForStage(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val caminoAccommodations: StateFlow<List<AccommodationEntity>> = _selectedCaminoId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList())
            else repository.getAccommodationsForCamino(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun getAccommodationsForStageFlow(stageId: Long): Flow<List<AccommodationEntity>> =
        repository.getAccommodationsForStage(stageId)

    private val _isExportingPdf = MutableStateFlow(false)
    val isExportingPdf: StateFlow<Boolean> = _isExportingPdf.asStateFlow()

    fun resetExportingState() {
        _isExportingPdf.value = false
    }

    private val _userMessage = MutableStateFlow<String?>(null)
    val userMessage: StateFlow<String?> = _userMessage.asStateFlow()

    fun clearUserMessage() {
        _userMessage.value = null
    }

    fun navigateToCamino(caminoId: Long, initialTab: Int = 0) {
        val target = caminos.value.firstOrNull { it.id == caminoId }
        val isTravel = target?.isTravelGuide ?: _isTravelProfile.value
        val prefs = getApplication<Application>().getSharedPreferences("ultreia_prefs", android.content.Context.MODE_PRIVATE)
        val editor = prefs.edit()
        editor.putLong("last_active_item_id", caminoId)
        editor.putBoolean("last_active_is_travel", isTravel)
        if (isTravel) {
            _lastSelectedTripId = caminoId
            editor.putLong("last_active_trip_id", caminoId)
        } else {
            _lastSelectedCaminoId = caminoId
            editor.putLong("last_active_camino_id", caminoId)
        }
        editor.apply()
        _isTravelProfile.value = isTravel
        _selectedCaminoId.value = caminoId
        _currentDestination.value = NavigationDestination.CaminoDetail(caminoId, initialTab)
    }

    fun navigateToStage(stageId: Long) {
        _selectedStageId.value = stageId
        _currentDestination.value = NavigationDestination.StageDetail(stageId)
    }

    fun navigateBack() {
        when (_currentDestination.value) {
            is NavigationDestination.StageDetail -> {
                val caminoId = _selectedCaminoId.value
                if (caminoId != null) {
                    _selectedStageId.value = null
                    _currentDestination.value = NavigationDestination.CaminoDetail(caminoId)
                } else {
                    _currentDestination.value = NavigationDestination.CaminoList
                }
            }
            is NavigationDestination.CaminoDetail -> {
                _selectedCaminoId.value = null
                _selectedStageId.value = null
                _currentDestination.value = NavigationDestination.CaminoList
            }
            NavigationDestination.CaminoList -> {
                // At root
            }
        }
    }

    /**
     * Resolves the formatted date of a stage according to Camino start date or stage custom date
     */
    fun resolveStageDate(stage: StageEntity): String {
        if (stage.date.isNotBlank()) return stage.date
        val currentCamino = selectedCamino.value
        return if (currentCamino != null && currentCamino.startDate.isNotBlank()) {
            AppStrings.calculateStageDate(currentCamino.startDate, stage.dayNumber - 1)
        } else {
            ""
        }
    }

    fun addCamino(
        title: String,
        subtitle: String,
        startDate: String,
        isTravelGuide: Boolean = false,
        coverPhotoUri: String? = null
    ) {
        viewModelScope.launch {
            val ctx = getApplication<Application>().applicationContext
            val localCover = coverPhotoUri?.takeIf { it.isNotBlank() }?.let {
                com.example.data.backup.MediaStorageHelper.copyUriToInternalMedia(ctx, it, "covers")
            }
            val id = repository.insertCamino(
                CaminoEntity(
                    title = title.ifBlank { if (isTravelGuide) "Mi Viaje" else "Mi Camino" },
                    subtitle = subtitle.ifBlank { if (isTravelGuide) "Ruta e itinerario de viaje" else "Ruta hacia Santiago de Compostela" },
                    pilgrimName = "",
                    startDate = startDate.ifBlank { "10/05/2026" },
                    isTravelGuide = isTravelGuide,
                    coverPhotoUri = localCover
                )
            )
            _userMessage.value = if (isTravelGuide) "¡Viaje \"$title\" creado con éxito!" else "¡Camino \"$title\" creado con éxito!"
            selectCamino(id)
        }
    }

    fun createSampleTrip() {
        viewModelScope.launch {
            _isTravelProfile.value = true
            val tripId = repository.insertCamino(
                CaminoEntity(
                    title = "Viaje a los Picos de Europa",
                    subtitle = "Ruta panorámica de montaña, valles y pueblos con encanto",
                    pilgrimName = "",
                    startDate = "15/06/2026",
                    isTravelGuide = true,
                    coverPhotoUri = null,
                    attachedFilesJson = "[]"
                )
            )
            repository.insertStage(
                StageEntity(
                    caminoId = tripId,
                    dayNumber = 1,
                    title = "Día 1: Cangas de Onís a Lagos de Covadonga",
                    origin = "Cangas de Onís",
                    destination = "Lagos de Covadonga",
                    distanceKm = 21.5,
                    elevationGainM = 980,
                    elevationLossM = 210,
                    estimatedTime = "5h 30m",
                    difficulty = "Media",
                    date = "15/06/2026",
                    isCompleted = true,
                    stageNotes = "Subida a los lagos Enol y Ercina. Imprescindible llevar calzado de senderismo y chaqueta para la cumbre. El amanecer en Covadonga es imperdible.",
                    diaryNotes = "Salimos temprano de Cangas de Onís cruzando el puente romano con su cruz. El ascenso hacia los lagos fue espectacular entre pastizales y nieblas matutinas.",
                    gpxTrackJson = null
                )
            )
            val stage2Id = repository.insertStage(
                StageEntity(
                    caminoId = tripId,
                    dayNumber = 2,
                    title = "Día 2: Poncebos a Caín (Ruta del Cares)",
                    origin = "Poncebos",
                    destination = "Caín (Ruta del Cares)",
                    distanceKm = 12.0,
                    elevationGainM = 320,
                    elevationLossM = 290,
                    estimatedTime = "3h 45m",
                    difficulty = "Fácil-Media",
                    date = "16/06/2026",
                    isCompleted = false,
                    stageNotes = "La garganta divina del río Cares tallada en roca vertical. Cruzar puentes colgantes sobre el abismo. Llevar abundante agua fresca y linterna.",
                    diaryNotes = "Uno de los senderos más impresionantes de Europa. Paredes de roca de más de mil metros de altura acompañando el curso del agua.",
                    gpxTrackJson = null
                )
            )
            repository.insertStage(
                StageEntity(
                    caminoId = tripId,
                    dayNumber = 3,
                    title = "Día 3: Arenas de Cabrales a Bulnes y Urriellu",
                    origin = "Arenas de Cabrales",
                    destination = "Bulnes y Naranjo de Bulnes",
                    distanceKm = 15.2,
                    elevationGainM = 750,
                    elevationLossM = 400,
                    estimatedTime = "4h 15m",
                    difficulty = "Media-Alta",
                    date = "17/06/2026",
                    isCompleted = false,
                    stageNotes = "Subida a la aldea de Bulnes por la Canal del Tejo. Mirador con panorámica directa al Picu Urriellu. Degustar queso de Cabrales con sidra.",
                    diaryNotes = "Día de alta montaña en una aldea sin coches comunicada únicamente por sendero y funicular subterráneo.",
                    gpxTrackJson = null
                )
            )
            repository.insertAccommodation(
                AccommodationEntity(
                    stageId = stage2Id,
                    name = "Hotel Rural Garganta del Cares",
                    address = "Carretera Poncebos s/n, Cabrales",
                    phone = "+34985845000",
                    roomOptionsJson = "[{\"typeName\":\"Doble\",\"price\":65.0},{\"typeName\":\"Individual\",\"price\":45.0}]",
                    notes = "Al pie del inicio de la ruta del Cares. Vistas sobrecogedoras al río y terraza para cenar tras la caminata."
                )
            )
            _userMessage.value = "¡Viaje de prueba \"Viaje a los Picos de Europa\" creado con éxito!"
            selectCamino(tripId)
        }
    }

    fun createSampleCamino() {
        viewModelScope.launch {
            _isTravelProfile.value = false
            val caminoId = repository.insertCamino(
                CaminoEntity(
                    title = "Camino Francés",
                    subtitle = "Los últimos 100 km de Sarria a Santiago de Compostela",
                    pilgrimName = "",
                    startDate = "10/05/2026",
                    isTravelGuide = false,
                    coverPhotoUri = null,
                    attachedFilesJson = "[]"
                )
            )
            repository.insertStage(
                StageEntity(
                    caminoId = caminoId,
                    dayNumber = 1,
                    title = "Etapa 1: Sarria a Portomarín",
                    origin = "Sarria",
                    destination = "Portomarín",
                    distanceKm = 22.2,
                    elevationGainM = 360,
                    elevationLossM = 410,
                    estimatedTime = "5h 30m",
                    difficulty = "Media",
                    date = "10/05/2026",
                    isCompleted = true,
                    stageNotes = "Caminata entre robledales y aldeas tradicionales gallegas. Descenso final cruzando el gran puente sobre el embalse de Belesar hacia Portomarín.",
                    diaryNotes = "Comenzamos nuestro Camino con entusiasmo en Sarria. Al sellar la credencial en Barbadelo sentimos el auténtico espíritu jacobeo.",
                    gpxTrackJson = null
                )
            )
            val stage2Id = repository.insertStage(
                StageEntity(
                    caminoId = caminoId,
                    dayNumber = 2,
                    title = "Etapa 2: Portomarín a Palas de Rei",
                    origin = "Portomarín",
                    destination = "Palas de Rei",
                    distanceKm = 24.8,
                    elevationGainM = 450,
                    elevationLossM = 320,
                    estimatedTime = "6h 15m",
                    difficulty = "Media",
                    date = "11/05/2026",
                    isCompleted = false,
                    stageNotes = "Subida tendida hacia la sierra de Ligonde. Buenas fuentes de agua y parada recomendada para descansar en Gonzar o Ventas de Narón.",
                    diaryNotes = "Jornada tranquila entre senderos de tierra y cruceiros centenarios.",
                    gpxTrackJson = null
                )
            )
            repository.insertStage(
                StageEntity(
                    caminoId = caminoId,
                    dayNumber = 3,
                    title = "Etapa 3: Palas de Rei a Arzúa",
                    origin = "Palas de Rei",
                    destination = "Arzúa",
                    distanceKm = 28.5,
                    elevationGainM = 380,
                    elevationLossM = 460,
                    estimatedTime = "7h 00m",
                    difficulty = "Media-Alta",
                    date = "12/05/2026",
                    isCompleted = false,
                    stageNotes = "Cruce de valles, riachuelos y bosques de eucaliptos. Parada obligatoria en Melide para degustar el tradicional pulpo á feira.",
                    diaryNotes = "Los bosques gallegos nos acompañan con su sombra y frescor hasta la villa del queso, Arzúa.",
                    gpxTrackJson = null
                )
            )
            repository.insertAccommodation(
                AccommodationEntity(
                    stageId = stage2Id,
                    name = "Albergue de Peregrinos Portomarín",
                    address = "Rúa do Peregrino 12, Portomarín",
                    phone = "+34982545100",
                    roomOptionsJson = "[{\"typeName\":\"Litera\",\"price\":15.0},{\"typeName\":\"Individual\",\"price\":35.0}]",
                    notes = "Albergue acogedor con terraza y vistas panorámicas al río Miño. Lavadero y zona de descanso."
                )
            )
            _userMessage.value = "¡Camino de prueba \"Camino Francés\" creado con éxito!"
            selectCamino(caminoId)
        }
    }

    fun updateCamino(camino: CaminoEntity) {
        viewModelScope.launch {
            repository.updateCamino(camino)
            _userMessage.value = "Camino actualizado"
        }
    }

    fun deleteCamino(camino: CaminoEntity) {
        viewModelScope.launch {
            repository.deleteCamino(camino)
            val prefs = getApplication<Application>().getSharedPreferences("ultreia_prefs", android.content.Context.MODE_PRIVATE)
            val editor = prefs.edit()
            if (prefs.getLong("last_active_item_id", -1L) == camino.id) {
                editor.remove("last_active_item_id")
            }
            if (camino.isTravelGuide) {
                if (prefs.getLong("last_active_trip_id", -1L) == camino.id) {
                    editor.remove("last_active_trip_id")
                }
                if (_lastSelectedTripId == camino.id) _lastSelectedTripId = null
            } else {
                if (prefs.getLong("last_active_camino_id", -1L) == camino.id) {
                    editor.remove("last_active_camino_id")
                }
                if (_lastSelectedCaminoId == camino.id) _lastSelectedCaminoId = null
            }
            editor.apply()
            if (_selectedCaminoId.value == camino.id) {
                _selectedCaminoId.value = null
                _selectedStageId.value = null
            }
            _userMessage.value = if (camino.isTravelGuide) "Viaje eliminado" else "Camino eliminado"
            navigateBack()
        }
    }

    fun clearAllCaminos() {
        viewModelScope.launch {
            repository.clearAllData()
            val prefs = getApplication<Application>().getSharedPreferences("ultreia_prefs", android.content.Context.MODE_PRIVATE)
            prefs.edit()
                .remove("last_active_item_id")
                .remove("last_active_camino_id")
                .remove("last_active_trip_id")
                .apply()
            _lastSelectedCaminoId = null
            _lastSelectedTripId = null
            _selectedCaminoId.value = null
            _selectedStageId.value = null
            _currentDestination.value = NavigationDestination.CaminoList
            _currentTab.value = MainTab.CAMINOS
            _userMessage.value = "Todos los caminos han sido eliminados"
        }
    }

    fun updateStageTitleNumber(title: String, newNumber: Int): String {
        val regex = Regex("""^([^\d]*?\b(?:Etapa|Stage|Étape|Tappa|Etappe|Etap|Día|Day|Jour|Giorno|Tag|Dag|Dzień|第)?\s*)\d+([:：\s\-].*|$)""", RegexOption.IGNORE_CASE)
        val match = regex.find(title.trim())
        return if (match != null) {
            val prefix = match.groupValues[1]
            val suffix = match.groupValues[2]
            "$prefix$newNumber$suffix"
        } else {
            val digitMatch = Regex("""^([^\d]*)\d+(.*)$""").find(title.trim())
            if (digitMatch != null) {
                "${digitMatch.groupValues[1]}$newNumber${digitMatch.groupValues[2]}"
            } else {
                title
            }
        }
    }

    fun addStage(
        caminoId: Long,
        title: String,
        origin: String,
        destination: String,
        distanceKm: Double,
        elevationGainM: Int,
        elevationLossM: Int,
        estimatedTime: String,
        difficulty: String,
        date: String = "",
        stageNotes: String = "",
        targetDay: Int? = null
    ) {
        viewModelScope.launch {
            val currentStages = repository.getStagesForCaminoOnce(caminoId).sortedBy { it.dayNumber }
            val nextDay = currentStages.size + 1
            val currentCamino = repository.getCaminoByIdOnce(caminoId)
            val preTargetDay = (targetDay ?: nextDay).coerceIn(1, nextDay)
            val finalDate = if (date.isNotBlank()) date
            else if (currentCamino != null && currentCamino.startDate.isNotBlank()) {
                AppStrings.calculateStageDate(currentCamino.startDate, preTargetDay - 1)
            } else ""

            val parsedFinalDate = parseLocalDate(finalDate)
            // Si la fecha introducida es anterior a etapas existentes, insertar en la posición cronológica correspondiente
            val finalTargetDay = if (parsedFinalDate != null && (targetDay == null || targetDay == nextDay)) {
                val earlierSlot = currentStages.firstOrNull { stg ->
                    val resolvedStr = stg.date.ifBlank {
                        if (currentCamino != null && currentCamino.startDate.isNotBlank()) {
                            AppStrings.calculateStageDate(currentCamino.startDate, stg.dayNumber - 1)
                        } else ""
                    }
                    val parsedExisting = parseLocalDate(resolvedStr)
                    parsedExisting != null && parsedExisting.isAfter(parsedFinalDate)
                }
                earlierSlot?.dayNumber ?: preTargetDay
            } else {
                preTargetDay
            }

            val isTravel = currentCamino?.isTravelGuide == true
            val stagePrefix = if (isTravel) AppStrings.get("day", _languageMode.value) else AppStrings.get("stage_prefix", _languageMode.value)
            val toConnector = AppStrings.get("to_connector", _languageMode.value)
            val finalTitle = title.ifBlank { "$stagePrefix $finalTargetDay: $origin $toConnector $destination" }

            if (finalTargetDay < nextDay) {
                // Desplazar etapas existentes con dayNumber >= finalTargetDay en orden descendente
                val stagesToShift = currentStages.filter { it.dayNumber >= finalTargetDay }.sortedByDescending { it.dayNumber }
                for (stg in stagesToShift) {
                    val shiftedNum = stg.dayNumber + 1
                    val shiftedTitle = updateStageTitleNumber(stg.title, shiftedNum)
                    var shiftedDate = stg.date
                    if (parsedFinalDate != null && stg.date.isNotBlank()) {
                        val parsedExisting = parseLocalDate(stg.date)
                        if (parsedExisting != null && parsedExisting.isEqual(parsedFinalDate)) {
                            shiftedDate = parsedExisting.plusDays(1).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                        }
                    }
                    repository.updateStage(stg.copy(dayNumber = shiftedNum, title = shiftedTitle, date = shiftedDate))
                }
            }

            repository.insertStage(
                StageEntity(
                    caminoId = caminoId,
                    dayNumber = finalTargetDay,
                    date = finalDate,
                    title = finalTitle,
                    origin = origin.ifBlank { "Inicio" },
                    destination = destination.ifBlank { "Fin" },
                    distanceKm = distanceKm,
                    elevationGainM = elevationGainM,
                    elevationLossM = elevationLossM,
                    estimatedTime = estimatedTime.ifBlank { "0" },
                    difficulty = difficulty.ifBlank { "Moderado" },
                    stageNotes = stageNotes
                )
            )

            if (finalTargetDay == 1 && finalDate.isNotBlank() && currentCamino != null) {
                if (currentCamino.startDate != finalDate) {
                    repository.updateCamino(currentCamino.copy(startDate = finalDate))
                }
            }

            val addedFmt = if (isTravel) AppStrings.get("day_added_msg", _languageMode.value) else AppStrings.get("stage_added_msg", _languageMode.value)
            _userMessage.value = if (addedFmt.contains("%d")) addedFmt.replace("%d", finalTargetDay.toString()) else "$addedFmt $finalTargetDay"
        }
    }

    fun toggleStageCompletion(stage: StageEntity) {
        viewModelScope.launch {
            val updated = stage.copy(isCompleted = !stage.isCompleted)
            repository.updateStage(updated)
            val currentCamino = repository.getCaminoByIdOnce(stage.caminoId)
            val isTravel = currentCamino?.isTravelGuide == true
            val prefix = if (isTravel) AppStrings.get("day", _languageMode.value) else AppStrings.get("stage_prefix", _languageMode.value)
            _userMessage.value = if (updated.isCompleted) "¡$prefix ${stage.dayNumber} marcada como completada! 🎉" else "$prefix ${stage.dayNumber} desmarcada"
        }
    }

    // Cascade Date Update State
    private val _pendingStageDateUpdate = MutableStateFlow<PendingStageDateUpdate?>(null)
    val pendingStageDateUpdate: StateFlow<PendingStageDateUpdate?> = _pendingStageDateUpdate.asStateFlow()

    fun dismissStageDateDialog() {
        _pendingStageDateUpdate.value = null
    }

    fun confirmStageDateUpdate(cascadeDates: Boolean) {
        val pending = _pendingStageDateUpdate.value ?: return
        _pendingStageDateUpdate.value = null
        viewModelScope.launch {
            applyStageUpdate(pending.updatedStage, cascadeDates)
        }
    }

    fun parseLocalDate(dateStr: String): LocalDate? {
        val clean = dateStr.trim()
        if (clean.isBlank()) return null
        val formatters = listOf(
            DateTimeFormatter.ofPattern("d/M/yyyy"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy"),
            DateTimeFormatter.ofPattern("d-M-yyyy"),
            DateTimeFormatter.ofPattern("dd-MM-yyyy"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd")
        )
        for (formatter in formatters) {
            try {
                return LocalDate.parse(clean, formatter)
            } catch (_: Exception) {}
        }
        try {
            val sdf = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
            val cal = Calendar.getInstance()
            val parsed = sdf.parse(clean)
            if (parsed != null) {
                cal.time = parsed
                return LocalDate.of(
                    cal.get(Calendar.YEAR),
                    cal.get(Calendar.MONTH) + 1,
                    cal.get(Calendar.DAY_OF_MONTH)
                )
            }
        } catch (_: Exception) {}
        return null
    }

    fun updateStage(stage: StageEntity) {
        viewModelScope.launch {
            val existing = repository.getStageByIdOnce(stage.id)
            val allStages = repository.getStagesForCaminoOnce(stage.caminoId).sortedBy { it.dayNumber }
            val oldDayNumber = existing?.dayNumber ?: stage.dayNumber
            val newDayNumber = stage.dayNumber

            if (oldDayNumber != newDayNumber && allStages.isNotEmpty()) {
                val targetPos = newDayNumber.coerceIn(1, allStages.size)
                val others = allStages.filter { it.id != stage.id }
                val reordered = others.toMutableList()
                val insertIndex = (targetPos - 1).coerceIn(0, reordered.size)
                reordered.add(insertIndex, stage)

                val currentCamino = repository.getCaminoByIdOnce(stage.caminoId)
                for ((index, s) in reordered.withIndex()) {
                    val assignedNum = index + 1
                    val newTitle = updateStageTitleNumber(s.title, assignedNum)
                    val toUpdate = if (s.id == stage.id) {
                        stage.copy(dayNumber = assignedNum, title = newTitle)
                    } else {
                        s.copy(dayNumber = assignedNum, title = newTitle)
                    }
                    repository.updateStage(toUpdate)
                }

                val firstStage = reordered.firstOrNull()
                if (firstStage != null && firstStage.date.isNotBlank() && currentCamino != null) {
                    if (currentCamino.startDate != firstStage.date) {
                        repository.updateCamino(currentCamino.copy(startDate = firstStage.date))
                    }
                }

                val isTravel = currentCamino?.isTravelGuide == true
                val movedFmt = if (isTravel) AppStrings.get("day_moved_msg", _languageMode.value) else AppStrings.get("stage_moved_msg", _languageMode.value)
                _userMessage.value = if (movedFmt.contains("%d")) movedFmt.replace("%d", targetPos.toString()) else "$movedFmt $targetPos"
                return@launch
            }

            val subsequentStages = allStages.filter { it.dayNumber > stage.dayNumber }

            val oldDate = existing?.date?.trim() ?: ""
            val newDate = stage.date.trim()
            val currentCamino = repository.getCaminoByIdOnce(stage.caminoId)
            val oldResolvedDate = if (oldDate.isNotBlank()) {
                oldDate
            } else if (currentCamino != null && currentCamino.startDate.isNotBlank()) {
                AppStrings.calculateStageDate(currentCamino.startDate, stage.dayNumber - 1).trim()
            } else {
                ""
            }

            val parsedOld = parseLocalDate(oldDate) ?: parseLocalDate(oldResolvedDate)
            val parsedNew = parseLocalDate(newDate)
            val dateChanged = parsedNew != null && parsedNew != parsedOld

            if (subsequentStages.isNotEmpty() && dateChanged) {
                _pendingStageDateUpdate.value = PendingStageDateUpdate(
                    stageId = stage.id,
                    newDate = newDate,
                    updatedStage = stage
                )
            } else {
                applyStageUpdate(stage, cascadeDates = false)
            }
        }
    }

    private suspend fun applyStageUpdate(stage: StageEntity, cascadeDates: Boolean) {
        repository.updateStage(stage)

        val currentCamino = repository.getCaminoByIdOnce(stage.caminoId)
        val allStages = repository.getStagesForCaminoOnce(stage.caminoId).sortedBy { it.dayNumber }

        // Si es la primera etapa, actualizar también la fecha de inicio del Camino/Viaje
        val isFirstStage = stage.dayNumber == 1 || allStages.firstOrNull()?.id == stage.id
        if (isFirstStage && stage.date.isNotBlank() && currentCamino != null) {
            if (currentCamino.startDate != stage.date) {
                repository.updateCamino(currentCamino.copy(startDate = stage.date))
            }
        }

        if (cascadeDates && stage.date.isNotBlank()) {
            val subsequentStages = allStages.filter { it.dayNumber > stage.dayNumber }.sortedBy { it.dayNumber }
            val initialDate = parseLocalDate(stage.date)
            if (initialDate != null) {
                var dateCursor: LocalDate = initialDate
                val formatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
                for (subsequent in subsequentStages) {
                    dateCursor = dateCursor.plusDays(1)
                    val newFormattedDate = dateCursor.format(formatter)
                    repository.updateStage(subsequent.copy(date = newFormattedDate))
                }
            }
            _userMessage.value = "Etapa del día ${stage.dayNumber} y etapas posteriores actualizadas"
        } else {
            _userMessage.value = "Etapa del día ${stage.dayNumber} actualizada"
        }
    }

    fun updateStageTips(stageId: Long, newTips: String) {
        viewModelScope.launch {
            val stg = repository.getStageByIdOnce(stageId)
            if (stg != null) {
                repository.updateStage(stg.copy(stageNotes = newTips))
                _userMessage.value = "Consejos del día actualizados"
            }
        }
    }

    fun deleteStage(stage: StageEntity, shouldNavigateBack: Boolean = false) {
        viewModelScope.launch {
            repository.deleteStage(stage)
            val remaining = repository.getStagesForCaminoOnce(stage.caminoId).sortedBy { it.dayNumber }
            val subsequent = remaining.filter { it.dayNumber > stage.dayNumber }.sortedBy { it.dayNumber }
            for (stg in subsequent) {
                val newNum = stg.dayNumber - 1
                val newTitle = updateStageTitleNumber(stg.title, newNum)
                repository.updateStage(stg.copy(dayNumber = newNum, title = newTitle))
            }
            val currentCamino = repository.getCaminoByIdOnce(stage.caminoId)
            val isTravel = currentCamino?.isTravelGuide == true
            _userMessage.value = if (isTravel) AppStrings.get("day_deleted_msg", _languageMode.value) else AppStrings.get("stage_deleted_msg", _languageMode.value)
            if (shouldNavigateBack) {
                navigateBack()
            }
        }
    }

    data class PendingGpxReplacement(
        val stageId: Long,
        val gpxContent: String,
        val distanceKm: Double,
        val gainM: Int,
        val lossM: Int
    )

    private val _pendingGpxReplacement = MutableStateFlow<PendingGpxReplacement?>(null)
    val pendingGpxReplacement: StateFlow<PendingGpxReplacement?> = _pendingGpxReplacement.asStateFlow()

    fun validateAndImportGpxToStage(stageId: Long, gpxContent: String, markAsCompleted: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            val parsed = try {
                GpxParser.parse(gpxContent)
            } catch (_: Exception) {
                null
            }
            if (parsed == null || parsed.points.isEmpty()) {
                _userMessage.value = "El archivo GPX no es válido o no contiene puntos de trazado."
                return@launch
            }
            val currentStage = repository.getStageByIdOnce(stageId)
            if (currentStage != null && !currentStage.gpxTrackJson.isNullOrBlank()) {
                _pendingGpxReplacement.value = PendingGpxReplacement(
                    stageId = stageId,
                    gpxContent = gpxContent,
                    distanceKm = parsed.distanceKm,
                    gainM = parsed.elevationGainM,
                    lossM = parsed.elevationLossM
                )
            } else {
                importGpxToStage(stageId, gpxContent, markAsCompleted)
            }
        }
    }

    fun confirmPendingGpxReplacement() {
        val pending = _pendingGpxReplacement.value ?: return
        _pendingGpxReplacement.value = null
        importGpxToStage(pending.stageId, pending.gpxContent, markAsCompleted = false)
    }

    fun dismissPendingGpxReplacement() {
        _pendingGpxReplacement.value = null
    }

    fun importGpxToStage(stageId: Long, gpxContent: String, markAsCompleted: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            val updated = repository.importGpxIntoStage(stageId, gpxContent, markAsCompleted)
            if (updated != null) {
                _userMessage.value = "¡GPX sincronizado! Datos: ${updated.distanceKm} km, +${updated.elevationGainM} m / -${updated.elevationLossM} m, Tiempo ${updated.estimatedTime}."
            } else {
                _userMessage.value = "Error al procesar el archivo GPX"
            }
        }
    }

    fun clearStageGpxData(stageId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val updated = repository.clearStageGpxData(stageId)
            if (updated != null) {
                _userMessage.value = "Datos de GPX eliminados y valores reiniciados."
            }
        }
    }

    fun addAccommodation(
        stageId: Long,
        name: String,
        address: String,
        phone: String,
        roomOptions: List<RoomPriceOption>,
        notes: String
    ) {
        viewModelScope.launch {
            val optionsJson = repository.serializeRoomOptions(roomOptions)
            repository.insertAccommodation(
                AccommodationEntity(
                    stageId = stageId,
                    name = name.ifBlank { "Albergue / Hospedaje" },
                    address = address,
                    phone = phone,
                    roomOptionsJson = optionsJson,
                    notes = notes
                )
            )
            _userMessage.value = "Alojamiento guardado"
        }
    }

    fun updateAccommodation(acc: AccommodationEntity) {
        viewModelScope.launch {
            repository.updateAccommodation(acc)
            _userMessage.value = "Alojamiento actualizado"
        }
    }

    fun deleteAccommodation(acc: AccommodationEntity) {
        viewModelScope.launch {
            repository.deleteAccommodation(acc)
            _userMessage.value = "Alojamiento eliminado"
        }
    }

    fun parseRoomOptions(json: String?): List<RoomPriceOption> {
        return repository.parseRoomOptions(json)
    }

    // Multiple Vivencias per Stage management
    fun parseVivencias(json: String?, fallbackNotes: String = "", fallbackPhotoUri: String? = null): List<VivenciaItem> {
        val list = mutableListOf<VivenciaItem>()
        if (!json.isNullOrBlank()) {
            try {
                val array = org.json.JSONArray(json)
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    list.add(
                        VivenciaItem(
                            id = obj.optString("id", java.util.UUID.randomUUID().toString()),
                            note = obj.optString("note", ""),
                            photoUri = obj.optString("photoUri").takeIf { it.isNotBlank() },
                            dateStr = obj.optString("dateStr", ""),
                            timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                        )
                    )
                }
            } catch (_: Exception) {}
        }
        if (list.isEmpty() && (fallbackNotes.isNotBlank() || !fallbackPhotoUri.isNullOrBlank())) {
            list.add(
                VivenciaItem(
                    id = "legacy_vivencia",
                    note = fallbackNotes,
                    photoUri = fallbackPhotoUri,
                    dateStr = "",
                    timestamp = System.currentTimeMillis()
                )
            )
        }
        return list
    }

    fun serializeVivencias(list: List<VivenciaItem>): String {
        val array = org.json.JSONArray()
        for (item in list) {
            val obj = org.json.JSONObject()
            obj.put("id", item.id)
            obj.put("note", item.note)
            obj.put("photoUri", item.photoUri ?: "")
            obj.put("dateStr", item.dateStr)
            obj.put("timestamp", item.timestamp)
            array.put(obj)
        }
        return array.toString()
    }

    fun addVivenciaToStage(stageId: Long, note: String, photoUri: String?, dateStr: String = "") {
        viewModelScope.launch {
            val ctx = getApplication<Application>().applicationContext
            val safePhotoUri = photoUri?.takeIf { it.isNotBlank() }?.let {
                com.example.data.backup.MediaStorageHelper.copyUriToInternalMedia(ctx, it, "vivencias")
            }
            val currentStage = repository.getStageByIdOnce(stageId) ?: return@launch
            val currentList = parseVivencias(currentStage.vivenciasJson, currentStage.diaryNotes, currentStage.diaryPhotoUri).toMutableList()
            currentList.add(
                VivenciaItem(
                    id = java.util.UUID.randomUUID().toString(),
                    note = note,
                    photoUri = safePhotoUri,
                    dateStr = dateStr,
                    timestamp = System.currentTimeMillis()
                )
            )
            val updatedJson = serializeVivencias(currentList)
            repository.updateStage(currentStage.copy(
                vivenciasJson = updatedJson,
                diaryNotes = currentList.firstOrNull()?.note ?: "",
                diaryPhotoUri = currentList.firstOrNull { !it.photoUri.isNullOrBlank() }?.photoUri
            ))
            _userMessage.value = "Vivencia guardada correctamente ✨"
        }
    }

    fun updateVivenciaInStage(stageId: Long, vivencia: VivenciaItem) {
        viewModelScope.launch {
            val ctx = getApplication<Application>().applicationContext
            val safePhoto = vivencia.photoUri?.takeIf { it.isNotBlank() }?.let {
                com.example.data.backup.MediaStorageHelper.copyUriToInternalMedia(ctx, it, "vivencias")
            }
            val safeVivencia = vivencia.copy(photoUri = safePhoto)
            val currentStage = repository.getStageByIdOnce(stageId) ?: return@launch
            val currentList = parseVivencias(currentStage.vivenciasJson, currentStage.diaryNotes, currentStage.diaryPhotoUri).map {
                if (it.id == safeVivencia.id) safeVivencia else it
            }
            val updatedJson = serializeVivencias(currentList)
            repository.updateStage(currentStage.copy(
                vivenciasJson = updatedJson,
                diaryNotes = currentList.firstOrNull()?.note ?: "",
                diaryPhotoUri = currentList.firstOrNull { !it.photoUri.isNullOrBlank() }?.photoUri
            ))
            _userMessage.value = "Vivencia actualizada"
        }
    }

    fun deleteVivenciaFromStage(stageId: Long, vivenciaId: String) {
        viewModelScope.launch {
            val currentStage = repository.getStageByIdOnce(stageId) ?: return@launch
            val currentList = parseVivencias(currentStage.vivenciasJson, currentStage.diaryNotes, currentStage.diaryPhotoUri).filter { it.id != vivenciaId }
            val updatedJson = serializeVivencias(currentList)
            repository.updateStage(currentStage.copy(
                vivenciasJson = updatedJson,
                diaryNotes = currentList.firstOrNull()?.note ?: "",
                diaryPhotoUri = currentList.firstOrNull { !it.photoUri.isNullOrBlank() }?.photoUri
            ))
            _userMessage.value = "Vivencia eliminada"
        }
    }

    // Stage Attached Files Management
    fun addStageAttachedFile(stageId: Long, name: String, uriStr: String, sizeBytes: Long = 0, mimeType: String = "") {
        viewModelScope.launch {
            val ctx = getApplication<Application>().applicationContext
            val localUri = com.example.data.backup.MediaStorageHelper.copyUriToInternalMedia(ctx, uriStr, "stage_files", name)
            val stage = repository.getStageByIdOnce(stageId) ?: return@launch
            val list = parseAttachedFiles(stage.attachedFilesJson).toMutableList()
            val existingIndex = list.indexOfFirst { it.name.equals(name, ignoreCase = true) }
            val newFile = AttachedFile(
                id = if (existingIndex != -1) list[existingIndex].id else java.util.UUID.randomUUID().toString(),
                name = name,
                uri = localUri,
                sizeBytes = sizeBytes,
                mimeType = mimeType
            )
            if (existingIndex != -1) {
                list[existingIndex] = newFile
            } else {
                list.add(newFile)
            }
            val updatedJson = serializeAttachedFiles(list)
            repository.updateStage(stage.copy(attachedFilesJson = updatedJson))
            _userMessage.value = if (existingIndex != -1) "Archivo \"$name\" sobreescrito y actualizado" else "Archivo \"$name\" adjuntado a la etapa"
        }
    }

    fun removeStageAttachedFile(stageId: Long, fileId: String) {
        viewModelScope.launch {
            val stage = repository.getStageByIdOnce(stageId) ?: return@launch
            val list = parseAttachedFiles(stage.attachedFilesJson).filter { it.id != fileId }
            val updatedJson = serializeAttachedFiles(list)
            repository.updateStage(stage.copy(attachedFilesJson = updatedJson))
            _userMessage.value = "Archivo de etapa eliminado"
        }
    }

    fun parseExpensePdfs(stage: StageEntity): List<AttachedFile> {
        val list = parseAttachedFiles(stage.expensePdfsJson).toMutableList()
        if (list.isEmpty() && !stage.expensePdfUri.isNullOrBlank()) {
            list.add(
                AttachedFile(
                    id = "legacy_expense_pdf",
                    name = stage.expensePdfName ?: "documento.pdf",
                    uri = stage.expensePdfUri,
                    mimeType = "application/pdf"
                )
            )
        }
        return list
    }

    fun updateStageExpenseAmount(stageId: Long, spentAmount: Double) {
        viewModelScope.launch {
            val stage = repository.getStageByIdOnce(stageId) ?: return@launch
            repository.updateStage(stage.copy(spentAmount = spentAmount))
        }
    }

    fun addStageExpensePdf(stageId: Long, name: String, filePath: String) {
        viewModelScope.launch {
            val ctx = getApplication<Application>().applicationContext
            val localUri = com.example.data.backup.MediaStorageHelper.copyUriToInternalMedia(ctx, filePath, "expense_pdfs", name)
            val stage = repository.getStageByIdOnce(stageId) ?: return@launch
            val list = parseExpensePdfs(stage).toMutableList()
            list.add(
                AttachedFile(
                    id = java.util.UUID.randomUUID().toString(),
                    name = name,
                    uri = localUri,
                    mimeType = "application/pdf"
                )
            )
            val json = serializeAttachedFiles(list)
            repository.updateStage(
                stage.copy(
                    expensePdfsJson = json,
                    expensePdfUri = null,
                    expensePdfName = null
                )
            )
        }
    }

    fun removeStageExpensePdf(stageId: Long, fileId: String) {
        viewModelScope.launch {
            val stage = repository.getStageByIdOnce(stageId) ?: return@launch
            val list = parseExpensePdfs(stage)
            val toRemove = list.find { it.id == fileId }
            val updatedList = list.filter { it.id != fileId }
            val json = serializeAttachedFiles(updatedList)
            repository.updateStage(
                stage.copy(
                    expensePdfsJson = json,
                    expensePdfUri = null,
                    expensePdfName = null
                )
            )
            if (toRemove != null) {
                try {
                    val f = java.io.File(toRemove.uri)
                    if (f.exists() && f.parentFile?.name == "expense_pdfs") {
                        f.delete()
                    }
                } catch (_: Exception) {}
            }
        }
    }

    // Agenda del Día (Solo en Viajes)
    fun addAgendaItem(stageId: Long, item: AgendaItem) {
        viewModelScope.launch {
            val stage = repository.getStageByIdOnce(stageId) ?: return@launch
            val list = parseAgenda(stage.agendaJson).toMutableList()
            list.add(item)
            val updatedJson = serializeAgenda(list)
            repository.updateStage(stage.copy(agendaJson = updatedJson))
            _userMessage.value = "Evento \"${item.title}\" añadido a la agenda"
        }
    }

    fun updateAgendaItem(stageId: Long, item: AgendaItem) {
        viewModelScope.launch {
            val stage = repository.getStageByIdOnce(stageId) ?: return@launch
            val list = parseAgenda(stage.agendaJson).toMutableList()
            val index = list.indexOfFirst { it.id == item.id }
            if (index != -1) {
                list[index] = item
            } else {
                list.add(item)
            }
            val updatedJson = serializeAgenda(list)
            repository.updateStage(stage.copy(agendaJson = updatedJson))
            _userMessage.value = "Evento de agenda actualizado"
        }
    }

    fun deleteAgendaItem(stageId: Long, itemId: String) {
        viewModelScope.launch {
            val stage = repository.getStageByIdOnce(stageId) ?: return@launch
            val list = parseAgenda(stage.agendaJson).filter { it.id != itemId }
            val updatedJson = serializeAgenda(list)
            repository.updateStage(stage.copy(agendaJson = updatedJson))
            _userMessage.value = "Evento de agenda eliminado"
        }
    }

    fun updateVivencias(stageId: Long, diaryNotes: String, photoUri: String?) {
        viewModelScope.launch {
            val currentStage = repository.getStageByIdOnce(stageId)
            if (currentStage != null) {
                val updated = currentStage.copy(
                    diaryNotes = diaryNotes,
                    diaryPhotoUri = photoUri ?: currentStage.diaryPhotoUri
                )
                repository.updateStage(updated)
                _userMessage.value = "Vivencias del día guardadas correctamente ✨"
            }
        }
    }

    fun exportToPdf(context: Context) {
        val currentCamino = selectedCamino.value
        if (currentCamino == null) {
            _userMessage.value = "Selecciona una ruta antes de exportar"
            _isExportingPdf.value = false
            return
        }
        val currentStages = stages.value

        viewModelScope.launch {
            _isExportingPdf.value = true
            try {
                val file = PdfExporter.generateAndSharePdf(context, currentCamino, currentStages, repository, _languageMode.value)
                if (file != null) {
                    _userMessage.value = "Guía de viaje en PDF generada con éxito."
                } else {
                    _userMessage.value = "No se pudo generar el documento PDF"
                }
            } catch (t: Throwable) {
                t.printStackTrace()
                _userMessage.value = "Error al generar PDF: ${t.message}"
            } finally {
                _isExportingPdf.value = false
            }
        }
    }

    fun exportStatsPdf(context: Context, isTotal: Boolean) {
        viewModelScope.launch {
            _isExportingPdf.value = true
            try {
                val isTravel = _isTravelProfile.value
                val targetCamino = if (isTotal) null else selectedCamino.value
                val allStagesList = repository.getAllStagesOnce()
                var completedRoutesCount = 0
                var totalRoutesCount = 0
                var completedRoutesDetails = emptyList<Pair<String, Int>>()
                val stageList = if (isTotal) {
                    val profileCaminos = repository.getAllCaminosOnce().filter { it.isTravelGuide == isTravel }
                    val profileCaminoIds = profileCaminos.map { it.id }.toSet()
                    val filteredStages = allStagesList.filter { it.caminoId in profileCaminoIds }
                    totalRoutesCount = profileCaminos.size
                    val dateFmt = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")
                    fun parseRouteStart(c: com.example.data.model.CaminoEntity): java.time.LocalDate? {
                        val s = c.startDate.trim()
                        if (s.isNotEmpty()) {
                            try { return java.time.LocalDate.parse(s, dateFmt) } catch (_: Exception) {}
                            try { return java.time.LocalDate.parse(s) } catch (_: Exception) {}
                        }
                        return filteredStages
                            .filter { it.caminoId == c.id && it.date.isNotBlank() }
                            .mapNotNull { st ->
                                val d = st.date.trim()
                                try { java.time.LocalDate.parse(d, dateFmt) } catch (_: Exception) {
                                    try { java.time.LocalDate.parse(d) } catch (_: Exception) { null }
                                }
                            }
                            .minOrNull()
                    }
                    val sortedProfileCaminos = profileCaminos.sortedWith(
                        compareBy<com.example.data.model.CaminoEntity>(
                            { c -> parseRouteStart(c) ?: java.time.LocalDate.MAX },
                            { c -> c.id }
                        )
                    )
                    val completedList = sortedProfileCaminos.mapNotNull { c ->
                        val cStages = filteredStages.filter { it.caminoId == c.id && it.distanceKm > 0.0 }
                        if (cStages.isNotEmpty() && cStages.all { it.isCompleted }) {
                            c.title to cStages.size
                        } else null
                    }
                    completedRoutesCount = completedList.size
                    completedRoutesDetails = completedList
                    filteredStages
                } else {
                    val cid = targetCamino?.id
                    if (cid != null) allStagesList.filter { it.caminoId == cid } else stages.value
                }
                val stageIds = stageList.map { it.id }.toSet()
                val totalExpenseEur = repository.getAllAccommodationsOnce()
                    .filter { it.stageId in stageIds }
                    .sumOf { acc ->
                        val options = parseRoomOptions(acc.roomOptionsJson)
                        if (options.isNotEmpty()) options.sumOf { it.priceEur } else 0.0
                    } + stageList.sumOf { it.spentAmount }
                val targetStats = repository.calculateStats(stageList)
                val file = PdfExporter.generateAndShareStatsPdf(
                    context = context,
                    isTotal = isTotal,
                    camino = targetCamino,
                    stats = targetStats,
                    stages = stageList,
                    languageMode = _languageMode.value,
                    isTravelProfile = isTravel,
                    completedRoutesCount = completedRoutesCount,
                    totalRoutesCount = totalRoutesCount,
                    totalExpenseEur = totalExpenseEur,
                    completedRoutesDetails = completedRoutesDetails
                )
                if (file != null) {
                    _userMessage.value = "Estadística de viaje exportada con éxito"
                } else {
                    _userMessage.value = "No se pudo generar el PDF de estadísticas"
                }
            } catch (t: Throwable) {
                t.printStackTrace()
                _userMessage.value = "Error al exportar estadística: ${t.message}"
            } finally {
                _isExportingPdf.value = false
            }
        }
    }

    // Attached files management
    fun addAttachedFile(caminoId: Long, name: String, uriStr: String, sizeBytes: Long = 0, mimeType: String = "") {
        viewModelScope.launch {
            val ctx = getApplication<Application>().applicationContext
            val localUri = com.example.data.backup.MediaStorageHelper.copyUriToInternalMedia(ctx, uriStr, "camino_files", name)
            val camino = repository.getCaminoByIdOnce(caminoId) ?: return@launch
            val list = parseAttachedFiles(camino.attachedFilesJson).toMutableList()
            list.add(
                AttachedFile(
                    id = java.util.UUID.randomUUID().toString(),
                    name = name,
                    uri = localUri,
                    sizeBytes = sizeBytes,
                    mimeType = mimeType
                )
            )
            val updatedJson = serializeAttachedFiles(list)
            repository.updateCamino(camino.copy(attachedFilesJson = updatedJson))
            _userMessage.value = "Archivo \"$name\" adjuntado con éxito"
        }
    }

    fun removeAttachedFile(caminoId: Long, fileId: String) {
        viewModelScope.launch {
            val camino = repository.getCaminoByIdOnce(caminoId) ?: return@launch
            val list = parseAttachedFiles(camino.attachedFilesJson).filter { it.id != fileId }
            val updatedJson = serializeAttachedFiles(list)
            repository.updateCamino(camino.copy(attachedFilesJson = updatedJson))
            _userMessage.value = "Archivo eliminado"
        }
    }

    fun parseAttachedFiles(json: String?): List<AttachedFile> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val array = org.json.JSONArray(json)
            val res = mutableListOf<AttachedFile>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                res.add(
                    AttachedFile(
                        id = obj.optString("id", i.toString()),
                        name = obj.optString("name", "Documento"),
                        uri = obj.optString("uri", ""),
                        mimeType = obj.optString("mimeType", ""),
                        sizeBytes = obj.optLong("sizeBytes", 0),
                        addedAt = obj.optLong("addedAt", System.currentTimeMillis())
                    )
                )
            }
            res
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun serializeAttachedFiles(files: List<AttachedFile>): String {
        val array = org.json.JSONArray()
        for (f in files) {
            val obj = org.json.JSONObject()
            obj.put("id", f.id)
            obj.put("name", f.name)
            obj.put("uri", f.uri)
            obj.put("mimeType", f.mimeType)
            obj.put("sizeBytes", f.sizeBytes)
            obj.put("addedAt", f.addedAt)
            array.put(obj)
        }
        return array.toString()
    }

    fun parseAgenda(json: String?): List<AgendaItem> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val array = org.json.JSONArray(json)
            val res = mutableListOf<AgendaItem>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val filesArray = obj.optJSONArray("files") ?: org.json.JSONArray()
                val filesList = mutableListOf<AttachedFile>()
                for (j in 0 until filesArray.length()) {
                    val fObj = filesArray.getJSONObject(j)
                    filesList.add(
                        AttachedFile(
                            id = fObj.optString("id", java.util.UUID.randomUUID().toString()),
                            name = fObj.optString("name", "Archivo"),
                            uri = fObj.optString("uri", ""),
                            mimeType = fObj.optString("mimeType", ""),
                            sizeBytes = fObj.optLong("sizeBytes", 0),
                            addedAt = fObj.optLong("addedAt", System.currentTimeMillis())
                        )
                    )
                }
                res.add(
                    AgendaItem(
                        id = obj.optString("id", java.util.UUID.randomUUID().toString()),
                        time = obj.optString("time", "08:00"),
                        title = obj.optString("title", "Actividad"),
                        description = obj.optString("description", ""),
                        files = filesList,
                        timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                    )
                )
            }
            res.sortedBy { it.time }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun serializeAgenda(items: List<AgendaItem>): String {
        val array = org.json.JSONArray()
        for (item in items) {
            val obj = org.json.JSONObject()
            obj.put("id", item.id)
            obj.put("time", item.time)
            obj.put("title", item.title)
            obj.put("description", item.description)
            obj.put("timestamp", item.timestamp)

            val filesArray = org.json.JSONArray()
            for (f in item.files) {
                val fObj = org.json.JSONObject()
                fObj.put("id", f.id)
                fObj.put("name", f.name)
                fObj.put("uri", f.uri)
                fObj.put("mimeType", f.mimeType)
                fObj.put("sizeBytes", f.sizeBytes)
                fObj.put("addedAt", f.addedAt)
                filesArray.put(fObj)
            }
            obj.put("files", filesArray)
            array.put(obj)
        }
        return array.toString()
    }

    /**
     * Asegura que el archivo GPX del Camino Inglés por Trazado Antiguo (Wikiloc ID: 128031925)
     * esté disponible en Archivos y Documentos del Camino.
     */
    fun checkAndAttachCaminoInglesGpx(camino: CaminoEntity) {
        if (camino.title.contains("Inglés", ignoreCase = true) || camino.title.contains("Ingles", ignoreCase = true)) {
            val list = parseAttachedFiles(camino.attachedFilesJson)
            if (list.none { it.name == com.example.data.gpx.CaminoInglesGpxProvider.FILE_NAME || it.id == "wikiloc_camino_ingles_128031925" }) {
                viewModelScope.launch {
                    val attached = com.example.data.gpx.CaminoInglesGpxProvider.createAttachedFile(getApplication())
                    val updatedList = list.toMutableList().apply { add(0, attached) }
                    val updatedJson = serializeAttachedFiles(updatedList)
                    repository.updateCamino(camino.copy(attachedFilesJson = updatedJson))
                }
            }
        }
    }

    /**
     * Asegura que el archivo GPX del Camino Inglés por Trazado Antiguo (Wikiloc ID: 128031925)
     * esté disponible en Archivos y Documentos de las etapas del Camino Inglés.
     */
    fun checkAndAttachStageCaminoInglesGpx(stage: StageEntity, camino: CaminoEntity?) {
        val isCaminoIngles = camino?.title?.let { it.contains("Inglés", ignoreCase = true) || it.contains("Ingles", ignoreCase = true) } == true
        if (isCaminoIngles) {
            val list = parseAttachedFiles(stage.attachedFilesJson)
            if (list.none { it.name == com.example.data.gpx.CaminoInglesGpxProvider.FILE_NAME || it.id == "wikiloc_camino_ingles_128031925" }) {
                viewModelScope.launch {
                    val attached = com.example.data.gpx.CaminoInglesGpxProvider.createAttachedFile(getApplication())
                    val updatedList = list.toMutableList().apply { add(0, attached) }
                    val updatedJson = serializeAttachedFiles(updatedList)
                    repository.updateStage(stage.copy(attachedFilesJson = updatedJson))
                }
            }
        }
    }
}
