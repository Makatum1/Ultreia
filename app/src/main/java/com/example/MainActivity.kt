package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.backup.GlobalBackupType
import com.example.ui.CaminoViewModel
import com.example.ui.MainTab
import com.example.ui.NavigationDestination
import com.example.ui.components.ThemeOptionRow
import com.example.ui.screens.*
import com.example.ui.settings.LanguageMode
import com.example.ui.settings.ThemeMode
import com.example.ui.theme.*
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    private val viewModel: CaminoViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            UltreiaTheme(themeMode = themeMode) {
                UltreiaApp(viewModel = viewModel)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UltreiaApp(viewModel: CaminoViewModel) {
    val context = LocalContext.current
    val languageMode by viewModel.languageMode.collectAsStateWithLifecycle()
    val currentTab by viewModel.currentTab.collectAsStateWithLifecycle()
    val isTravelProfile by viewModel.isTravelProfile.collectAsStateWithLifecycle()
    val destination by viewModel.currentDestination.collectAsStateWithLifecycle()
    val caminos by viewModel.caminos.collectAsStateWithLifecycle()
    val selectedCamino by viewModel.selectedCamino.collectAsStateWithLifecycle()
    val stages by viewModel.stages.collectAsStateWithLifecycle()
    val selectedStage by viewModel.selectedStage.collectAsStateWithLifecycle()
    val accommodations by viewModel.stageAccommodations.collectAsStateWithLifecycle()
    val stats by viewModel.caminoStats.collectAsStateWithLifecycle()
    val isExportingPdf by viewModel.isExportingPdf.collectAsStateWithLifecycle()
    val userMessage by viewModel.userMessage.collectAsStateWithLifecycle()
    val conflictDialogState by viewModel.conflictDialogState.collectAsStateWithLifecycle()
    val cloudAuthIntentSender by viewModel.cloudAuthIntentSender.collectAsStateWithLifecycle()
    val showBackupReminderDialog by viewModel.showBackupReminderDialog.collectAsStateWithLifecycle()
    val daysSinceLastBackup by viewModel.daysSinceLastBackup.collectAsStateWithLifecycle()

    val cloudAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onCloudAuthResolutionResult(context, result.data)
    }

    LaunchedEffect(cloudAuthIntentSender) {
        val sender = cloudAuthIntentSender
        if (sender != null) {
            cloudAuthLauncher.launch(IntentSenderRequest.Builder(sender).build())
        }
    }

    var showAddStageDialog by remember { mutableStateOf(false) }
    var stageToEdit by remember { mutableStateOf<com.example.data.model.StageEntity?>(null) }
    var showSettingsModal by remember { mutableStateOf(false) }

    // Splash Screen on launch: 4 seconds duration or tap to enter
    // Displays ONLY the image (no icon on top), shifted slightly to the left
    var showSplash by rememberSaveable { mutableStateOf(true) }

    LaunchedEffect(showSplash) {
        if (showSplash) {
            delay(4000)
            showSplash = false
        }
    }

    LaunchedEffect(showSplash, caminos.size) {
        if (!showSplash && caminos.isNotEmpty()) {
            viewModel.checkBackupReminderIfNeeded(true)
        }
    }

    if (showSplash) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable { showSplash = false }
        ) {
            Image(
                painter = painterResource(id = R.drawable.portada_splash),
                contentDescription = "Portada Ultreia",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alignment = Alignment.Center
            )
        }
        return
    }

    val prefs = remember { context.getSharedPreferences("ultreia_prefs", android.content.Context.MODE_PRIVATE) }
    var showWelcomeModal by remember {
        mutableStateOf(!prefs.getBoolean("hasSeenTravelModeModal", false))
    }

    if (showWelcomeModal) {
        AlertDialog(
            onDismissRequest = {
                prefs.edit().putBoolean("hasSeenTravelModeModal", true).apply()
                showWelcomeModal = false
            },
            icon = {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .background(PilgrimYellow.copy(alpha = 0.25f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Luggage,
                        contentDescription = null,
                        tint = CaminoBlueDark,
                        modifier = Modifier.size(30.dp)
                    )
                }
            },
            title = {
                Text(
                    text = "¡Bienvenido a Ultreia!",
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    color = CaminoBlue
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Ultreia cuenta con dos perfiles para acompañarte en tus aventuras:",
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center
                    )
                    Surface(
                        color = CaminoBlue.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Puedes pulsar el icono de la maleta 🧳 (ubicado en la parte superior) en cualquier momento para cambiar al perfil de Modo Viaje o volver al Modo Caminos.",
                                style = MaterialTheme.typography.bodySmall,
                                color = CaminoBlueDark,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        prefs.edit().putBoolean("hasSeenTravelModeModal", true).apply()
                        showWelcomeModal = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CaminoBlue),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Entendido", fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(userMessage) {
        userMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearUserMessage()
        }
    }

    // Default select first or last active Camino/Trip for the active profile if none is selected
    LaunchedEffect(caminos, selectedCamino, isTravelProfile) {
        if (selectedCamino == null && caminos.isNotEmpty()) {
            val filtered = caminos.filter { it.isTravelGuide == isTravelProfile }
            val prefs = context.getSharedPreferences("ultreia_prefs", android.content.Context.MODE_PRIVATE)
            val key = if (isTravelProfile) "last_active_trip_id" else "last_active_camino_id"
            val lastId = prefs.getLong(key, -1L)
            val target = (if (lastId != -1L) filtered.firstOrNull { it.id == lastId } else null)
                ?: filtered.firstOrNull()
            if (target != null) {
                viewModel.selectCamino(target.id)
            }
        }
    }

    // Persist current active Camino/Trip when leaving app (pause/stop lifecycle)
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, selectedCamino, isTravelProfile) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                val cid = selectedCamino?.id
                if (cid != null) {
                    val p = context.getSharedPreferences("ultreia_prefs", android.content.Context.MODE_PRIVATE)
                    val isTravel = selectedCamino?.isTravelGuide ?: isTravelProfile
                    p.edit()
                        .putLong("last_active_item_id", cid)
                        .putBoolean("last_active_is_travel", isTravel)
                        .putLong(if (isTravel) "last_active_trip_id" else "last_active_camino_id", cid)
                        .apply()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                tonalElevation = 8.dp,
                windowInsets = NavigationBarDefaults.windowInsets.only(WindowInsetsSides.Bottom),
                modifier = Modifier.testTag("main_bottom_navigation_bar")
            ) {
                // Button 1: Caminos / Viajes
                NavigationBarItem(
                    selected = currentTab == MainTab.CAMINOS && destination !is NavigationDestination.StageDetail,
                    onClick = { viewModel.selectTab(MainTab.CAMINOS) },
                    icon = {
                        Icon(
                            imageVector = if (isTravelProfile) Icons.Default.Luggage else Icons.Default.Hiking,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp)
                        )
                    },
                    label = {
                        Text(
                            text = viewModel.string(if (isTravelProfile) "tab_trips" else "tab_caminos", languageMode),
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            softWrap = false,
                            letterSpacing = (-0.3).sp
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = CaminoBlue,
                        indicatorColor = PilgrimYellowLight
                    ),
                    modifier = Modifier.testTag("btn_bottom_caminos")
                )

                // Button 2: Etapas / Días
                NavigationBarItem(
                    selected = currentTab == MainTab.STAGES && destination !is NavigationDestination.StageDetail,
                    onClick = { viewModel.selectTab(MainTab.STAGES) },
                    icon = {
                        Icon(
                            Icons.Default.ViewDay,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp)
                        )
                    },
                    label = {
                        Text(
                            text = viewModel.string(if (isTravelProfile) "tab_days" else "tab_stages", languageMode),
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            softWrap = false,
                            letterSpacing = (-0.3).sp
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = CaminoBlue,
                        indicatorColor = PilgrimYellowLight
                    ),
                    modifier = Modifier.testTag("btn_bottom_stages")
                )

                // Button 3: Mapa
                NavigationBarItem(
                    selected = currentTab == MainTab.MAP && destination !is NavigationDestination.StageDetail,
                    onClick = { viewModel.selectTab(MainTab.MAP) },
                    icon = {
                        Icon(
                            Icons.Default.Map,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp)
                        )
                    },
                    label = {
                        Text(
                            text = viewModel.string("tab_map", languageMode),
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            softWrap = false,
                            letterSpacing = (-0.3).sp
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = CaminoBlue,
                        indicatorColor = PilgrimYellowLight
                    ),
                    modifier = Modifier.testTag("btn_bottom_map")
                )

                // Button 4: Datos (formerly Estadísticas)
                NavigationBarItem(
                    selected = currentTab == MainTab.STATS && destination !is NavigationDestination.StageDetail,
                    onClick = { viewModel.selectTab(MainTab.STATS) },
                    icon = {
                        Icon(
                            Icons.Default.BarChart,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp)
                        )
                    },
                    label = {
                        Text(
                            text = viewModel.string("tab_stats", languageMode),
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            softWrap = false,
                            letterSpacing = (-0.3).sp
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = CaminoBlue,
                        indicatorColor = PilgrimYellowLight
                    ),
                    modifier = Modifier.testTag("btn_bottom_stats")
                )

                // Button 5: Ajustes
                NavigationBarItem(
                    selected = currentTab == MainTab.SETTINGS && destination !is NavigationDestination.StageDetail,
                    onClick = { viewModel.selectTab(MainTab.SETTINGS) },
                    icon = {
                        Icon(
                            Icons.Default.Tune,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp)
                        )
                    },
                    label = {
                        Text(
                            text = viewModel.string("settings", languageMode),
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            softWrap = false,
                            letterSpacing = (-0.3).sp
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = CaminoBlue,
                        indicatorColor = PilgrimYellowLight
                    ),
                    modifier = Modifier.testTag("btn_bottom_settings")
                )

                // Button 6: Ayuda (interrogante a la derecha de Ajustes)
                NavigationBarItem(
                    selected = currentTab == MainTab.HELP && destination !is NavigationDestination.StageDetail,
                    onClick = { viewModel.selectTab(MainTab.HELP) },
                    icon = {
                        Icon(
                            Icons.AutoMirrored.Filled.HelpOutline,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    label = {
                        Text(
                            text = viewModel.string("tab_help", languageMode),
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            softWrap = false,
                            letterSpacing = (-0.3).sp
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = CaminoBlue,
                        indicatorColor = PilgrimYellowLight
                    ),
                    modifier = Modifier.testTag("btn_bottom_help")
                )
            }
        },
        floatingActionButton = {
            val activeList = caminos.filter { it.isTravelGuide == isTravelProfile }
            val targetCamino = selectedCamino ?: activeList.firstOrNull()
            val isViewingStageDetail = destination is NavigationDestination.StageDetail && selectedStage != null
            if (currentTab == MainTab.STAGES && !isViewingStageDetail && targetCamino != null) {
                FloatingActionButton(
                    onClick = {
                        viewModel.resetExportingState()
                        if (selectedCamino == null) {
                            viewModel.selectCamino(targetCamino.id)
                        }
                        showAddStageDialog = true
                    },
                    containerColor = if (isTravelProfile) CaminoBlueDark else CaminoBlue,
                    contentColor = Color.White,
                    modifier = Modifier.testTag("fab_add_stage_main")
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = if (isTravelProfile) viewModel.string("new_trip_day") else viewModel.string("new_camino_stage")
                    )
                }
            }
        },
        modifier = Modifier.fillMaxSize()
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (destination is NavigationDestination.StageDetail && selectedStage != null) {
                StageDetailScreen(
                    stage = selectedStage!!,
                    accommodations = accommodations,
                    viewModel = viewModel,
                    onBack = { viewModel.navigateBack() }
                )
            } else {
                // Direct vertical-only tab rendering: eliminates crashes and lateral swipes
                when (currentTab) {
                    MainTab.CAMINOS -> {
                        CaminoListScreen(
                            caminos = caminos,
                            viewModel = viewModel,
                            onSelectCamino = { id -> viewModel.selectCamino(id) }
                        )
                    }

                    MainTab.STAGES -> {
                        if (selectedCamino != null) {
                            StagesListTab(
                                camino = selectedCamino!!,
                                stages = stages,
                                stats = stats,
                                viewModel = viewModel,
                                onStageClick = { stageId -> viewModel.navigateToStage(stageId) },
                                onToggleStage = { stage -> viewModel.toggleStageCompletion(stage) },
                                onEditStage = { stage -> stageToEdit = stage }
                            )
                        } else {
                            NoCaminoSelectedState(
                                message = "Crea tu primer camino o viaje para ver y gestionar sus etapas diarias.",
                                onCreateCamino = { viewModel.selectTab(MainTab.CAMINOS) }
                            )
                        }
                    }

                    MainTab.MAP -> {
                        if (selectedCamino != null) {
                            InteractiveMapScreen(
                                camino = selectedCamino!!,
                                stages = stages,
                                onStageClick = { stageId -> viewModel.navigateToStage(stageId) },
                                viewModel = viewModel
                            )
                        } else {
                            NoCaminoSelectedState(
                                message = "Crea tu primer camino o viaje para ver el mapa interactivo y tus rutas.",
                                onCreateCamino = { viewModel.selectTab(MainTab.CAMINOS) }
                            )
                        }
                    }

                    MainTab.STATS -> {
                        StatsScreen(
                            camino = selectedCamino,
                            stages = stages,
                            stats = stats,
                            viewModel = viewModel
                        )
                    }

                    MainTab.SETTINGS -> {
                        SettingsScreen(
                            viewModel = viewModel,
                            selectedCamino = selectedCamino
                        )
                    }

                    MainTab.HELP -> {
                        com.example.ui.screens.HelpScreen(
                            viewModel = viewModel
                        )
                    }
                }
            }

            LaunchedEffect(isExportingPdf) {
                if (isExportingPdf) {
                    delay(12000)
                    viewModel.resetExportingState()
                }
            }

            if (isExportingPdf) {
                Surface(
                    color = Color.Black.copy(alpha = 0.5f),
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable { viewModel.resetExportingState() }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(24.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                CircularProgressIndicator(color = CaminoBlue)
                                Text("Procesando datos...", fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
    }

    // Overwrite Confirmation Dialog for Import Conflicts
    if (conflictDialogState != null) {
        val conflict = conflictDialogState!!.conflict
        val isTravel = conflict.existingCamino.isTravelGuide
        val entityType = if (isTravel) viewModel.string("this_trip") else viewModel.string("this_camino")
        val displayName = conflict.existingCamino.title
        val rawTemplate = viewModel.string("camino_exists_overwrite")
        val confirmMsg = try {
            String.format(rawTemplate, entityType, displayName)
        } catch (_: Exception) {
            "El $entityType \"$displayName\" ya existe. ¿Quieres sobreescribirlo junto a todas las etapas?"
        }

        AlertDialog(
            onDismissRequest = { viewModel.cancelAllConflicts() },
            title = {
                Text(
                    text = viewModel.string("camino_exists_title"),
                    fontWeight = FontWeight.Bold,
                    color = CaminoBlue
                )
            },
            text = {
                Text(confirmMsg)
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.resolveConflict(overwrite = true) },
                    colors = ButtonDefaults.buttonColors(containerColor = CaminoBlue)
                ) {
                    Text(viewModel.string("overwrite_yes"))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.resolveConflict(overwrite = false) }) {
                    Text(viewModel.string("overwrite_no"))
                }
            }
        )
    }

    val pendingStageDateUpdate by viewModel.pendingStageDateUpdate.collectAsStateWithLifecycle()
    if (pendingStageDateUpdate != null) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissStageDateDialog() },
            title = {
                Text(
                    text = viewModel.string("date_cascade_title"),
                    fontWeight = FontWeight.Bold,
                    color = CaminoBlue
                )
            },
            text = {
                Text(
                    text = viewModel.string("date_cascade_desc")
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmStageDateUpdate(cascadeDates = true) },
                    colors = ButtonDefaults.buttonColors(containerColor = CaminoBlue)
                ) {
                    Text(viewModel.string("date_cascade_yes"))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.confirmStageDateUpdate(cascadeDates = false) }
                ) {
                    Text(viewModel.string("date_cascade_no"))
                }
            }
        )
    }

    if (showBackupReminderDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissBackupReminderForToday() },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Backup, contentDescription = null, tint = CaminoBlue)
                    Spacer(Modifier.width(8.dp))
                    Text("Copia de seguridad recomendada", fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Llevas $daysSinceLastBackup días sin hacer una copia de seguridad completa de tus Caminos y Viajes. ¿Dónde deseas guardarla ahora?",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(
                        onClick = {
                            viewModel.dismissBackupReminderForToday()
                            viewModel.startCloudBackupUpload(context)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = CaminoBlue),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("En la Nube (Google Drive)", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = {
                            viewModel.dismissBackupReminderForToday()
                            viewModel.exportGlobalBackup(context, GlobalBackupType.COMPLETE_ALL)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Copia Local (ZIP completo)", fontWeight = FontWeight.Bold)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { viewModel.dismissBackupReminderForToday() }) {
                    Text("Más tarde")
                }
            }
        )
    }

    val activeCaminoForAdd = selectedCamino ?: caminos.firstOrNull { it.isTravelGuide == isTravelProfile }
    if (showAddStageDialog && activeCaminoForAdd != null) {
        val isTravel = activeCaminoForAdd.isTravelGuide
        val nextDay = stages.size + 1
        val defaultDate = com.example.ui.settings.AppStrings.calculateStageDate(
            activeCaminoForAdd.startDate.ifBlank { "15/05/2026" },
            nextDay - 1
        )
        AddStageDialog(
            nextDay = nextDay,
            initialDate = defaultDate,
            isTravel = isTravel,
            caminoStartDate = activeCaminoForAdd.startDate,
            viewModel = viewModel,
            onDismiss = { showAddStageDialog = false },
            onConfirm = { origin, dest, km, gain, loss, time, diff, date, notes, targetDay ->
                val stagePrefix = if (isTravel) viewModel.string("day") else viewModel.string("stage_prefix")
                val toConnector = viewModel.string("to_connector")
                viewModel.addStage(
                    caminoId = activeCaminoForAdd.id,
                    title = "$stagePrefix $targetDay: $origin $toConnector $dest",
                    origin = origin,
                    destination = dest,
                    distanceKm = km,
                    elevationGainM = gain,
                    elevationLossM = loss,
                    estimatedTime = time,
                    difficulty = diff,
                    date = date,
                    stageNotes = notes,
                    targetDay = targetDay
                )
                showAddStageDialog = false
            }
        )
    }

    if (stageToEdit != null) {
        EditStageDialog(
            stage = stageToEdit!!,
            viewModel = viewModel,
            onDismiss = { stageToEdit = null },
            onSave = { updated ->
                viewModel.updateStage(updated)
                stageToEdit = null
            }
        )
    }

    if (showSettingsModal) {
        ModalBottomSheet(
            onDismissRequest = { showSettingsModal = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            SettingsScreen(
                viewModel = viewModel,
                selectedCamino = selectedCamino
            )
        }
    }
}

// Collapsible accordion Settings Screen
@Composable
fun SettingsScreen(
    viewModel: CaminoViewModel,
    selectedCamino: com.example.data.model.CaminoEntity? = null
) {
    val context = LocalContext.current
    val currentLang by viewModel.languageMode.collectAsStateWithLifecycle()
    val caminos by viewModel.caminos.collectAsStateWithLifecycle()
    val isTravelProfile by viewModel.isTravelProfile.collectAsStateWithLifecycle()
    val cloudEmail by viewModel.cloudEmail.collectAsStateWithLifecycle()
    val cloudBackups by viewModel.cloudBackups.collectAsStateWithLifecycle()
    val showCloudBackupPicker by viewModel.showCloudBackupPicker.collectAsStateWithLifecycle()
    val hasGroqApiKeyConfigured by viewModel.hasGroqApiKeyConfigured.collectAsStateWithLifecycle()
    val hasGeoapifyApiKeyConfigured by viewModel.hasGeoapifyApiKeyConfigured.collectAsStateWithLifecycle()

    var isLanguageExpanded by remember { mutableStateOf(false) }
    var isExportImportExpanded by remember { mutableStateOf(false) }
    var showExportSelectionDialog by remember { mutableStateOf(false) }
    var showGlobalExportDialog by remember { mutableStateOf(false) }
    var showGlobalImportDialog by remember { mutableStateOf(false) }
    var showGroqApiKeyDialog by remember { mutableStateOf(false) }
    var showGeoapifyApiKeyDialog by remember { mutableStateOf(false) }

    // File picker launcher for ZIP and JSON import
    val importFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importFromUri(context, uri)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = viewModel.string("settings"),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = CaminoBlue
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = viewModel.string("settings_desc"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Accordion 2: Idioma (Collapsed by default, only Español and English, NO Sistema)
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { isLanguageExpanded = !isLanguageExpanded }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Language, contentDescription = null, tint = CaminoBlue, modifier = Modifier.size(24.dp))
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(viewModel.string("language"), fontWeight = FontWeight.Bold)
                                Text(
                                    "${currentLang.localizedName} (${currentLang.displayName})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Icon(
                            imageVector = if (isLanguageExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (isLanguageExpanded) "Comprimir" else "Desplegar",
                            tint = CaminoBlue
                        )
                    }

                    AnimatedVisibility(
                        visible = isLanguageExpanded,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HorizontalDivider(modifier = Modifier.padding(bottom = 8.dp))
                            val sortedLanguages = remember(currentLang) {
                                val collator = java.text.Collator.getInstance(java.util.Locale.forLanguageTag(currentLang.code))
                                LanguageMode.entries.sortedWith { a, b ->
                                    val nameA = viewModel.string("lang_${a.code.lowercase()}")
                                    val nameB = viewModel.string("lang_${b.code.lowercase()}")
                                    collator.compare(nameA, nameB)
                                }
                            }
                            sortedLanguages.forEach { mode ->
                                ThemeOptionRow(
                                    title = viewModel.string("lang_${mode.code.lowercase()}"),
                                    subtitle = mode.localizedName,
                                    isSelected = currentLang == mode,
                                    onClick = { viewModel.setLanguageMode(mode) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Accordion 3: Sección Reconfigurada "Exportar e Importar"
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { isExportImportExpanded = !isExportImportExpanded }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.SwapVert, contentDescription = null, tint = CaminoBlue, modifier = Modifier.size(24.dp))
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(viewModel.string("export_import_title"), fontWeight = FontWeight.Bold)
                                Text(
                                    viewModel.string("export_import_desc"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Icon(
                            imageVector = if (isExportImportExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (isExportImportExpanded) "Comprimir" else "Desplegar",
                            tint = CaminoBlue
                        )
                    }

                    AnimatedVisibility(
                        visible = isExportImportExpanded,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HorizontalDivider(modifier = Modifier.padding(bottom = 8.dp))

                            // 1. Two Main Buttons: "Exportar" e "Importar"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = { showExportSelectionDialog = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = CaminoBlue),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("btn_main_export")
                                ) {
                                    Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(viewModel.string("export_btn"), fontWeight = FontWeight.Bold)
                                }

                                Button(
                                    onClick = {
                                        importFileLauncher.launch(arrayOf("application/zip", "application/json", "*/*"))
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = PilgrimYellow),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("btn_main_import")
                                ) {
                                    Icon(Icons.Default.FileDownload, contentDescription = null, tint = CaminoBlueDark, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(viewModel.string("import_btn"), color = CaminoBlueDark, fontWeight = FontWeight.Bold)
                                }
                            }

                            Spacer(Modifier.height(6.dp))
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                            Text(
                                text = viewModel.string("backup_section_title"),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = CaminoBlue
                            )

                            // 2. Extra Button: "Exportar Backup Completo"
                            OutlinedButton(
                                onClick = { showGlobalExportDialog = true },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Default.FileUpload, contentDescription = null, tint = CaminoBlue)
                                Spacer(Modifier.width(8.dp))
                                Text(viewModel.string("export_complete_backup"), fontWeight = FontWeight.Bold)
                            }
                            Text(
                                text = "Exporta todos los datos guardados de ambos perfiles (Caminos y Viajes)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 4.dp)
                            )

                            // 3. Extra Button: "Importar Backup Completo"
                            FilledTonalButton(
                                onClick = { showGlobalImportDialog = true },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Default.FileDownload, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(viewModel.string("import_complete_backup"), fontWeight = FontWeight.Bold)
                            }
                            Text(
                                text = "Restaura y clasifica automáticamente los datos de ambos perfiles (Caminos y Viajes)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 4.dp)
                            )

                            if (!cloudEmail.isNullOrBlank()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            Icons.Default.CloudDone,
                                            contentDescription = null,
                                            tint = CaminoBlue,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Google Drive: $cloudEmail",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    TextButton(
                                        onClick = { viewModel.signOutCloud(context) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                    ) {
                                        Text("Cerrar sesión", fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Sección: Inteligencia Artificial (Groq) - Clave cifrada por dispositivo
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showGroqApiKeyDialog = true },
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Key, contentDescription = null, tint = CaminoBlue)
                        Column {
                            Text("Clave API de Groq (IA)", fontWeight = FontWeight.Bold)
                            Text(
                                text = if (hasGroqApiKeyConfigured) {
                                    "Configurada y cifrada en este dispositivo"
                                } else {
                                    "Sin configurar (toca para introducirla una vez)"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = CaminoBlue)
                }
            }
        }

        // Sección: Búsqueda de lugares con Geoapify (Clave opcional cifrada)
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showGeoapifyApiKeyDialog = true },
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.TravelExplore, contentDescription = null, tint = CaminoBlue)
                        Column {
                            Text("Clave API de Geoapify (Lugares)", fontWeight = FontWeight.Bold)
                            Text(
                                text = if (hasGeoapifyApiKeyConfigured) {
                                    "Configurada y cifrada (búsqueda avanzada activa)"
                                } else {
                                    "Opcional: mejora búsqueda de pueblos y erratas"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = CaminoBlue)
                }
            }
        }

        // Apartado final: Dedicatoria y Agradecimiento
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = PilgrimYellow.copy(alpha = 0.12f)),
                border = androidx.compose.foundation.BorderStroke(1.dp, PilgrimYellow.copy(alpha = 0.35f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.Explore,
                        contentDescription = null,
                        tint = CaminoBlueDark,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "\"Cada kilómetro de esta app está dedicado a quienes hacen el camino más bonito. Gracias infinitas a mi madre Tere, a mi padre Juanchu, a mis hermanas, cuñados y sobrinos, a Jorge, a mis amigos y a los nuevos amigos que deja el camino... y, en especial, a mi mujer y a mis hijas, Ángela y María, por acompañarme (y aguantarme) en todas mis locas aventuras.\"",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontStyle = FontStyle.Italic,
                            lineHeight = 21.sp
                        ),
                        color = CaminoBlueDark,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        item { Spacer(Modifier.height(32.dp)) }
    }

    // Dialog para seleccionar tipo de Backup Global: Caminos, Viajes o Completo
    if (showGlobalExportDialog) {
        AlertDialog(
            onDismissRequest = { showGlobalExportDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.FileUpload, contentDescription = null, tint = CaminoBlue)
                    Spacer(Modifier.width(8.dp))
                    Text("Copia de Seguridad Global", fontWeight = FontWeight.Bold, color = CaminoBlue)
                }
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Elige qué datos deseas respaldar en el archivo ZIP:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Opción 1: Caminos
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.exportGlobalBackup(context, GlobalBackupType.CAMINOS_ONLY)
                                showGlobalExportDialog = false
                            },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(viewModel.string("backup_caminos_only"), fontWeight = FontWeight.Bold, color = CaminoBlue)
                            Text(viewModel.string("backup_caminos_desc"), style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    // Opción 2: Viajes
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.exportGlobalBackup(context, GlobalBackupType.VIAJES_ONLY)
                                showGlobalExportDialog = false
                            },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(viewModel.string("backup_trips_only"), fontWeight = FontWeight.Bold, color = CaminoBlue)
                            Text(viewModel.string("backup_trips_desc"), style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    // Opción 3: Completo (Caminos y Viajes)
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.exportGlobalBackup(context, GlobalBackupType.COMPLETE_ALL)
                                showGlobalExportDialog = false
                            },
                        colors = CardDefaults.cardColors(containerColor = PilgrimYellow.copy(alpha = 0.25f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(viewModel.string("backup_all_both"), fontWeight = FontWeight.Bold, color = CaminoBlueDark)
                            Text(viewModel.string("backup_all_desc"), style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    // Opción 4: En la Nube (Google Drive)
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showGlobalExportDialog = false
                                viewModel.startCloudBackupUpload(context)
                            },
                        colors = CardDefaults.cardColors(containerColor = CaminoBlue.copy(alpha = 0.14f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, tint = CaminoBlue)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("En la Nube (Google Drive)", fontWeight = FontWeight.Bold, color = CaminoBlue)
                                Text(
                                    text = if (!cloudEmail.isNullOrBlank()) {
                                        "Subir copia completa a $cloudEmail"
                                    } else {
                                        "Inicia sesión con Google y sube ambos perfiles con GPX y archivos"
                                    },
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showGlobalExportDialog = false }) {
                    Text(viewModel.string("cancel"))
                }
            }
        )
    }

    // Global Import Selection Dialog: Local File vs Google Drive Cloud
    if (showGlobalImportDialog) {
        AlertDialog(
            onDismissRequest = { showGlobalImportDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.FileDownload, contentDescription = null, tint = CaminoBlue)
                    Spacer(Modifier.width(8.dp))
                    Text(viewModel.string("import_complete_backup"), fontWeight = FontWeight.Bold, color = CaminoBlue)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Elige desde dónde quieres restaurar tu copia de seguridad:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showGlobalImportDialog = false
                                importFileLauncher.launch(arrayOf("application/zip", "application/json", "*/*"))
                            },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, tint = CaminoBlue)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("Desde el dispositivo", fontWeight = FontWeight.Bold, color = CaminoBlue)
                                Text("Seleccionar archivo ZIP o JSON guardado en el teléfono", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showGlobalImportDialog = false
                                viewModel.startCloudBackupImport(context)
                            },
                        colors = CardDefaults.cardColors(containerColor = CaminoBlue.copy(alpha = 0.14f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.CloudDownload, contentDescription = null, tint = CaminoBlue)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("En la Nube (Google Drive)", fontWeight = FontWeight.Bold, color = CaminoBlue)
                                Text(
                                    text = if (!cloudEmail.isNullOrBlank()) {
                                        "Recoger copia automáticamente desde $cloudEmail"
                                    } else {
                                        "Inicia sesión con Google y restaura tu copia automáticamente"
                                    },
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showGlobalImportDialog = false }) {
                    Text(viewModel.string("cancel"))
                }
            }
        )
    }

    // Cloud Backup Picker Dialog when multiple backups exist in Google Drive
    if (showCloudBackupPicker) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissCloudBackupPicker() },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null, tint = CaminoBlue)
                    Spacer(Modifier.width(8.dp))
                    Text("Copias en Google Drive", fontWeight = FontWeight.Bold, color = CaminoBlue)
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Selecciona la copia de seguridad que deseas restaurar:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    for (backup in cloudBackups) {
                        val sizeMb = String.format(java.util.Locale.US, "%.2f MB", backup.sizeBytes / (1024.0 * 1024.0))
                        val dateLabel = backup.modifiedTime.take(10)
                        OutlinedButton(
                            onClick = { viewModel.selectCloudBackupToImport(context, backup) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(backup.name, fontWeight = FontWeight.Bold, color = CaminoBlue)
                                Text("Fecha: $dateLabel  •  Tamaño: $sizeMb", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissCloudBackupPicker() }) {
                    Text(viewModel.string("cancel"))
                }
            }
        )
    }

    if (showGroqApiKeyDialog) {
        var apiKeyInput by remember { mutableStateOf("") }
        var keyVisible by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showGroqApiKeyDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Key, contentDescription = null, tint = CaminoBlue)
                    Spacer(Modifier.width(8.dp))
                    Text("Clave API de Groq", fontWeight = FontWeight.Bold, color = CaminoBlue)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Introduce la clave API de Groq (gsk_...) una sola vez en este dispositivo. Se guardará cifrada con Android Keystore y fuera de copias de seguridad.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        label = { Text("Clave API de Groq") },
                        singleLine = true,
                        visualTransformation = if (keyVisible) {
                            androidx.compose.ui.text.input.VisualTransformation.None
                        } else {
                            androidx.compose.ui.text.input.PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { keyVisible = !keyVisible }) {
                                Icon(
                                    imageVector = if (keyVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (keyVisible) "Ocultar" else "Mostrar"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.saveGroqApiKey(apiKeyInput)
                        showGroqApiKeyDialog = false
                    },
                    enabled = apiKeyInput.trim().isNotBlank()
                ) {
                    Text("Guardar")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (hasGroqApiKeyConfigured) {
                        TextButton(
                            onClick = {
                                viewModel.saveGroqApiKey("")
                                showGroqApiKeyDialog = false
                            }
                        ) {
                            Text("Borrar", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    TextButton(onClick = { showGroqApiKeyDialog = false }) {
                        Text(viewModel.string("cancel"))
                    }
                }
            }
        )
    }

    if (showGeoapifyApiKeyDialog) {
        var geoKeyInput by remember { mutableStateOf("") }
        var geoKeyVisible by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showGeoapifyApiKeyDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.TravelExplore, contentDescription = null, tint = CaminoBlue)
                    Spacer(Modifier.width(8.dp))
                    Text("Clave API de Geoapify", fontWeight = FontWeight.Bold, color = CaminoBlue)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Introduce tu clave gratuita de Geoapify (geoapify.com) para buscar pueblos y lugares con tolerancia a tildes, orden cambiado, erratas e idiomas. Se guarda cifrada con Android Keystore.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = geoKeyInput,
                        onValueChange = { geoKeyInput = it },
                        label = { Text("Clave API de Geoapify") },
                        singleLine = true,
                        visualTransformation = if (geoKeyVisible) {
                            androidx.compose.ui.text.input.VisualTransformation.None
                        } else {
                            androidx.compose.ui.text.input.PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { geoKeyVisible = !geoKeyVisible }) {
                                Icon(
                                    imageVector = if (geoKeyVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (geoKeyVisible) "Ocultar" else "Mostrar"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.saveGeoapifyApiKey(geoKeyInput)
                        showGeoapifyApiKeyDialog = false
                    },
                    enabled = geoKeyInput.trim().isNotBlank()
                ) {
                    Text("Guardar")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (hasGeoapifyApiKeyConfigured) {
                        TextButton(
                            onClick = {
                                viewModel.saveGeoapifyApiKey("")
                                showGeoapifyApiKeyDialog = false
                            }
                        ) {
                            Text("Borrar", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    TextButton(onClick = { showGeoapifyApiKeyDialog = false }) {
                        Text(viewModel.string("cancel"))
                    }
                }
            }
        )
    }

    // Export Selection Dialog: All vs Individual (Generates ZIP)
    if (showExportSelectionDialog) {
        AlertDialog(
            onDismissRequest = { showExportSelectionDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.FileUpload, contentDescription = null, tint = CaminoBlue)
                    Spacer(Modifier.width(8.dp))
                    Text(viewModel.string("export_zip_btn"), fontWeight = FontWeight.Bold, color = CaminoBlue)
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Elige qué deseas exportar en un archivo comprimido ZIP:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Option: All caminos / viajes (dynamic by active profile)
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.exportGlobalBackup(
                                    context = context,
                                    backupType = if (isTravelProfile) GlobalBackupType.VIAJES_ONLY else GlobalBackupType.CAMINOS_ONLY
                                )
                                showExportSelectionDialog = false
                            },
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = PilgrimYellow.copy(alpha = 0.25f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.FolderZip, contentDescription = null, tint = CaminoBlueDark)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = if (isTravelProfile) "Todos los Viajes" else "Todos los Caminos",
                                    fontWeight = FontWeight.Bold,
                                    color = CaminoBlueDark
                                )
                                Text(
                                    text = if (isTravelProfile) "Genera un ZIP con todos tus viajes guardados" else "Genera un ZIP con todos tus caminos guardados",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }

                    if (caminos.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "O selecciona una ruta individual:",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = CaminoBlue
                        )

                        for (cam in caminos) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.exportZip(
                                        context = context,
                                        caminoIds = listOf(cam.id),
                                        isAll = false,
                                        title = cam.title
                                    )
                                    showExportSelectionDialog = false
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (cam.isTravelGuide) Icons.Default.Luggage else Icons.Default.Hiking,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = CaminoBlue
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = cam.title,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showExportSelectionDialog = false }) {
                    Text("Cerrar")
                }
            }
        )
    }
}

@Composable
fun NoCaminoSelectedState(
    message: String,
    onCreateCamino: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .background(CaminoBlue.copy(alpha = 0.12f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Hiking,
                        contentDescription = null,
                        tint = CaminoBlue,
                        modifier = Modifier.size(32.dp)
                    )
                }
                Text(
                    text = "No hay ninguna ruta seleccionada",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = CaminoBlue,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = onCreateCamino,
                    colors = ButtonDefaults.buttonColors(containerColor = CaminoBlue),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Crear tu primera Ruta", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
