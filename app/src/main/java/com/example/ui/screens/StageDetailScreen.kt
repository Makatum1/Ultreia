package com.example.ui.screens

import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.ui.components.DifficultySelectionGroup
import com.example.ui.components.TownAutoCompleteField
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import com.example.data.gpx.GpxParser
import com.example.data.model.AccommodationEntity
import com.example.data.model.AgendaItem
import com.example.data.model.AttachedFile
import com.example.data.model.RoomPriceOption
import com.example.data.model.StageEntity
import com.example.data.model.VivenciaItem
import com.example.ui.CaminoViewModel
import com.example.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StageDetailScreen(
    stage: StageEntity,
    accommodations: List<AccommodationEntity>,
    viewModel: CaminoViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }
    val context = LocalContext.current

    val activeCamino by viewModel.selectedCamino.collectAsStateWithLifecycle()
    val isTravel = activeCamino?.isTravelGuide == true
    val isCaminoIngles = remember(activeCamino) {
        val title = activeCamino?.title ?: ""
        title.contains("Inglés", ignoreCase = true) || title.contains("Ingles", ignoreCase = true)
    }
    val points by produceState(initialValue = emptyList<com.example.data.model.GpxPoint>(), stage.gpxTrackJson) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            GpxParser.deserializePoints(stage.gpxTrackJson)
        }
    }
    val hasGpx = !stage.gpxTrackJson.isNullOrBlank() && points.isNotEmpty()
    val showFichaTecnica = !isTravel || hasGpx

    // Agenda State (Solo en Viajes)
    var showAddAgendaDialog by remember { mutableStateOf(false) }
    var selectedAgendaItemForDetail by remember { mutableStateOf<AgendaItem?>(null) }
    var previewPhotoUri by remember { mutableStateOf<String?>(null) }
    val agendaItems = remember(stage.agendaJson) {
        viewModel.parseAgenda(stage.agendaJson)
    }

    var showEditStageDialog by remember { mutableStateOf(false) }
    var showEditTipsDialog by remember { mutableStateOf(false) }
    var showAddAccommodationDialog by remember { mutableStateOf(false) }
    var showGpxImportDialog by remember { mutableStateOf(false) }

    // Consejos del día expanded state
    var isTipsExpanded by remember { mutableStateOf(false) }

    // Asegura que el GPX del Camino Inglés esté adjunto en Archivos y Documentos de la etapa
    LaunchedEffect(stage.id, activeCamino) {
        viewModel.checkAndAttachStageCaminoInglesGpx(stage, activeCamino)
    }

    // Vivencias State
    var showAddVivenciaDialog by remember { mutableStateOf(false) }
    var vivenciaToEdit by remember { mutableStateOf<VivenciaItem?>(null) }
    var vivenciaToDelete by remember { mutableStateOf<VivenciaItem?>(null) }
    val vivencias = remember(stage.vivenciasJson, stage.diaryNotes, stage.diaryPhotoUri) {
        viewModel.parseVivencias(stage.vivenciasJson, stage.diaryNotes, stage.diaryPhotoUri)
    }

    val formattedStageDate = remember(stage) {
        viewModel.resolveStageDate(stage)
    }

    val pendingGpxReplacement by viewModel.pendingGpxReplacement.collectAsStateWithLifecycle()

    if (pendingGpxReplacement != null) {
        val pending = pendingGpxReplacement!!
        AlertDialog(
            onDismissRequest = { viewModel.dismissPendingGpxReplacement() },
            title = {
                Text("¿Sustituir GPX actual?", fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "Esta etapa ya tiene un track GPX guardado. El nuevo archivo GPX es válido (${String.format(java.util.Locale.US, "%.1f", pending.distanceKm)} km, +${pending.gainM} m / -${pending.lossM} m). ¿Deseas reemplazar el anterior?",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmPendingGpxReplacement() },
                    colors = ButtonDefaults.buttonColors(containerColor = CaminoBlue)
                ) {
                    Text("Sustituir GPX")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissPendingGpxReplacement() }) {
                    Text("Cancelar")
                }
            }
        )
    }

    // GPX file picker
    val gpxFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val inputStream = context.contentResolver.openInputStream(uri)
                val content = inputStream?.bufferedReader()?.use { it.readText() }
                if (!content.isNullOrBlank()) {
                    viewModel.validateAndImportGpxToStage(stage.id, content, markAsCompleted = false)
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Error al leer archivo GPX: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Scaffold(
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    ) {
                        val stagePrefix = if (activeCamino?.isTravelGuide == true || isTravel) viewModel.string("day") else viewModel.string("stage_prefix")
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "$stagePrefix ${stage.dayNumber}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = CaminoBlue
                            )
                            if (formattedStageDate.isNotBlank()) {
                                Spacer(Modifier.width(8.dp))
                                Surface(
                                    color = PilgrimYellow.copy(alpha = 0.25f),
                                    shape = RoundedCornerShape(4.dp)
                                ) {
                                    Text(
                                        text = formattedStageDate,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = PilgrimYellowDark,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(5.dp))

                        val originClean = stage.origin.trim().ifBlank { "—" }
                        val destClean = stage.destination.trim().ifBlank { "—" }

                        Text(
                            text = originClean,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        Spacer(Modifier.height(4.dp))

                        Text(
                            text = destClean,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(bottom = 2.dp)
                        )
                    }

                    IconButton(
                        onClick = { showEditStageDialog = true },
                        modifier = Modifier.testTag("stage_edit_button")
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = "Editar etapa", tint = CaminoBlue)
                    }
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item { Spacer(Modifier.height(4.dp)) }

            // Stage Status and Quick Completion Button
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (stage.isCompleted) CaminoGreen.copy(alpha = 0.12f) else CaminoBlueLight
                    ),
                    shape = RoundedCornerShape(16.dp)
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
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .background(if (stage.isCompleted) CaminoGreen else CaminoBlue, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (stage.isCompleted) Icons.Default.Check else Icons.AutoMirrored.Filled.DirectionsWalk,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(26.dp)
                                )
                            }

                            Column {
                                val completedTitle = if (isTravel) viewModel.string("day_finished_excl") else viewModel.string("stage_finished_excl")
                                val pendingTitle = if (isTravel) viewModel.string("day_pending") else viewModel.string("stage_pending")
                                Text(
                                    text = if (stage.isCompleted) completedTitle else pendingTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (stage.isCompleted) CaminoGreen else CaminoBlueDark
                                )
                                Text(
                                    text = if (stage.isCompleted) viewModel.string("synced_map") else viewModel.string("modify_or_upload_gpx"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Button(
                            onClick = { viewModel.toggleStageCompletion(stage) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (stage.isCompleted) CaminoGreen else CaminoBlue
                            ),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 44.dp)
                                .testTag("btn_toggle_stage_completed")
                        ) {
                            Text(
                                text = if (stage.isCompleted) "${viewModel.string("completed")} ✓" else viewModel.string("mark_done"),
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Route Metrics Card (Ficha Técnica: En Viajes solo visible si tiene GPX; en Caminos siempre)
            if (showFichaTecnica) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (isTravel) "${viewModel.string("technical_sheet")} (${viewModel.string("day")})" else "${viewModel.string("technical_sheet")} (${viewModel.string("stage_prefix")})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = CaminoBlue
                                )

                                IconButton(
                                    onClick = { showEditStageDialog = true },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = viewModel.string("edit_btn"), tint = CaminoBlue, modifier = Modifier.size(18.dp))
                                }
                            }

                            Spacer(Modifier.height(10.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                StageMetricItem(viewModel.string("distance"), "${stage.distanceKm} km", Icons.Default.Straighten)
                                StageMetricItem(viewModel.string("elevation_gain_short"), "+${stage.elevationGainM} m", Icons.AutoMirrored.Filled.TrendingUp)
                                StageMetricItem(viewModel.string("elevation_loss_short"), "-${stage.elevationLossM} m", Icons.AutoMirrored.Filled.TrendingDown)
                                StageMetricItem(viewModel.string("est_time"), stage.estimatedTime, Icons.Default.Schedule)
                            }

                            Spacer(Modifier.height(12.dp))
                            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                            Spacer(Modifier.height(12.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Terrain, contentDescription = null, tint = PilgrimYellowDark, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(viewModel.string("difficulty"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                            }

                            Spacer(Modifier.height(8.dp))

                            DifficultySelectionGroup(
                                selectedDifficulty = stage.difficulty,
                                onSelectDifficulty = { newDiff ->
                                    viewModel.updateStage(stage.copy(difficulty = newDiff))
                                },
                                viewModel = viewModel
                            )
                        }
                    }
                }
            }

            // Map Navigation & GPX upload buttons
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val uriStr = "geo:0,0?q=" + Uri.encode("${stage.origin} to ${stage.destination}")
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uriStr))
                            try {
                                context.startActivity(intent)
                            } catch (_: Exception) {
                                val webUri = "https://www.openstreetmap.org/search?query=" + Uri.encode(stage.destination)
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(webUri)))
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_stage_map_nav"),
                        colors = ButtonDefaults.buttonColors(containerColor = CaminoBlue),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Navigation, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(viewModel.string("view_on_maps"), fontSize = 12.sp)
                    }

                    OutlinedButton(
                        onClick = { showGpxImportDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_stage_upload_gpx"),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = CaminoBlue)
                    ) {
                        Icon(
                            if (hasGpx) Icons.Default.Sync else Icons.Default.UploadFile,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (hasGpx) viewModel.string("replace_gpx_btn") else viewModel.string("upload_gpx_btn"), fontSize = 12.sp)
                    }
                }
            }

            // CONSEJOS DEL DÍA (Editable, 3 lines with ellipsis & tap to expand)
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("stage_tips_card"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    if (isTravel) Icons.AutoMirrored.Filled.Article else Icons.Default.Lightbulb,
                                    contentDescription = null,
                                    tint = PilgrimYellowDark,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (isTravel) viewModel.string("trip_tips") else viewModel.string("stage_tips"),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = CaminoBlue
                                )
                            }

                            TextButton(
                                onClick = { showEditTipsDialog = true },
                                modifier = Modifier.testTag("btn_edit_tips")
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp), tint = CaminoBlue)
                                Spacer(Modifier.width(4.dp))
                                Text(viewModel.string("edit_btn"), fontSize = 12.sp, color = CaminoBlue)
                            }
                        }

                        Spacer(Modifier.height(6.dp))

                        val tipsText = viewModel.localizeNotes(stage.stageNotes, stage.origin, stage.destination).ifBlank {
                            if (isTravel) "No hay un resumen registrado para hoy. Toca en 'Editar' para escribir qué te espera en la jornada de hoy."
                            else "No hay consejos específicos registrados para hoy. Toca en 'Editar' para añadir recomendaciones de calzado, fuentes de agua o tramos técnicos."
                        }

                        // 3-line text with ellipsis and tap to toggle full text
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { isTipsExpanded = !isTipsExpanded }
                                .animateContentSize()
                        ) {
                            Text(
                                text = tipsText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = if (isTipsExpanded) Int.MAX_VALUE else 3,
                                overflow = TextOverflow.Ellipsis
                            )

                            Spacer(Modifier.height(4.dp))

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(top = 2.dp)
                            ) {
                                Text(
                                    text = if (isTipsExpanded) "Ver menos ▲" else "... Ver más ▼",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = CaminoBlue
                                )
                            }
                        }

                        if (isCaminoIngles) {
                            Spacer(Modifier.height(12.dp))
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = null,
                                        tint = CaminoBlue,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = "Variante recomendada:",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = CaminoBlue
                                        )
                                        Text(
                                            text = "Ruta por el Trazado Antiguo",
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontWeight = FontWeight.Bold,
                                                textDecoration = TextDecoration.Underline
                                            ),
                                            color = CaminoBlue,
                                            modifier = Modifier.clickable {
                                                try {
                                                    val intent = Intent(
                                                        Intent.ACTION_VIEW,
                                                        Uri.parse("https://es.wikiloc.com/rutas-senderismo/ferrol-a-santiago-camino-ingles-por-trazado-antiguo-128031925")
                                                    )
                                                    context.startActivity(intent)
                                                } catch (e: Exception) {
                                                    Toast.makeText(context, "No se pudo abrir el navegador", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // NUEVA SECCIÓN: AGENDA DEL DÍA (Solo en Viajes, debajo del resumen)
            if (isTravel) {
                item {
                    AgendaSectionCard(
                        agendaItems = agendaItems,
                        onAddClick = { showAddAgendaDialog = true },
                        onItemClick = { item -> selectedAgendaItemForDetail = item }
                    )
                }
            }

            // ALOJAMIENTOS SECTION
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${viewModel.string("accommodations")} (${accommodations.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = CaminoBlue
                    )

                    FilledTonalButton(
                        onClick = { showAddAccommodationDialog = true },
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("btn_add_accommodation")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(viewModel.string("add_btn"), fontSize = 12.sp)
                    }
                }
            }

            if (accommodations.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Default.Hotel, contentDescription = null, tint = CaminoBlue, modifier = Modifier.size(36.dp))
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = viewModel.string("no_accommodations"),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Añade albergues u hostales con sus teléfonos, ubicación en el mapa y precios.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(accommodations, key = { it.id }) { acc ->
                    AccommodationCard(
                        acc = acc,
                        viewModel = viewModel,
                        context = context
                    )
                }
            }

            // VIVENCIAS DIARIAS (Multiple journal entries with notes & photos)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    ) {
                        Text(
                            text = "${viewModel.string("daily_memories")} (${vivencias.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = CaminoBlue
                        )
                        Text(
                            text = "Añade tantas anotaciones y fotos como desees",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    FilledTonalButton(
                        onClick = { showAddVivenciaDialog = true },
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 40.dp)
                            .testTag("btn_add_vivencia")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(viewModel.string("add_memory"), fontSize = 12.sp, maxLines = 1)
                    }
                }
            }

            if (vivencias.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Default.AutoStories, contentDescription = null, tint = CaminoBlue, modifier = Modifier.size(36.dp))
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Sin vivencias registradas aún para este día",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Pulsa 'Añadir vivencia' para guardar anécdotas, recuerdos y fotos ilimitadas de la jornada.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                items(vivencias, key = { it.id }) { viv ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vivencia_item_${viv.id}"),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(14.dp),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Surface(
                                    color = CaminoBlueLight,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.BookmarkBorder, contentDescription = null, modifier = Modifier.size(12.dp), tint = CaminoBlueDark)
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = if (viv.dateStr.isNotBlank()) viv.dateStr else "Vivencia del día",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = CaminoBlueDark
                                        )
                                    }
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { vivenciaToEdit = viv },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = "Editar", tint = CaminoBlue, modifier = Modifier.size(16.dp))
                                    }
                                    Spacer(Modifier.width(4.dp))
                                    IconButton(
                                        onClick = { vivenciaToDelete = viv },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "Eliminar", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }

                            if (viv.note.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = viv.note,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            if (!viv.photoUri.isNullOrBlank()) {
                                Spacer(Modifier.height(10.dp))
                                AsyncImage(
                                    model = viv.photoUri,
                                    contentDescription = "Foto de vivencia",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(200.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .border(1.dp, MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp)),
                                    contentScale = ContentScale.Crop
                                )
                            }
                        }
                    }
                }
            }

            // GASTOS DE LA ETAPA / DÍA (Debajo de Vivencias)
            item {
                StageExpenseSection(
                    stage = stage,
                    isTravel = isTravel,
                    viewModel = viewModel
                )
            }

            // ARCHIVOS Y DOCUMENTOS DE LA ETAPA (Right below vivencias)
            item {
                StageAttachedFilesSection(
                    stage = stage,
                    viewModel = viewModel
                )
            }

            item { Spacer(Modifier.height(32.dp)) }
        }
    }

    // Edit Stage Dialog (Manual origin, destination, distance, elevation, time, difficulty, date)
    if (showEditStageDialog) {
        EditStageDialog(
            stage = stage,
            viewModel = viewModel,
            isTravel = isTravel,
            onDismiss = { showEditStageDialog = false },
            onSave = { updated ->
                viewModel.updateStage(updated)
                showEditStageDialog = false
            }
        )
    }

    // Edit Tips Dialog
    if (showEditTipsDialog) {
        val displayedTips = viewModel.localizeNotes(stage.stageNotes, stage.origin, stage.destination)
        EditTipsDialog(
            currentTips = displayedTips,
            stage = stage,
            isTravel = isTravel,
            viewModel = viewModel,
            onDismiss = { showEditTipsDialog = false },
            onSave = { newTips ->
                viewModel.updateStageTips(stage.id, newTips)
                showEditTipsDialog = false
            }
        )
    }

    // Add Accommodation Dialog with Room Type Selector
    if (showAddAccommodationDialog) {
        AddAccommodationDialog(
            stageId = stage.id,
            viewModel = viewModel,
            onDismiss = { showAddAccommodationDialog = false },
            onSave = { name, address, phone, options, notes ->
                viewModel.addAccommodation(stage.id, name, address, phone, options, notes)
                showAddAccommodationDialog = false
            }
        )
    }

    // GPX Import Dialog
    if (showGpxImportDialog) {
        GpxImportDialog(
            stage = stage,
            onDismiss = { showGpxImportDialog = false },
            onPickFile = {
                showGpxImportDialog = false
                gpxFileLauncher.launch("*/*")
            },
            onClearData = {
                viewModel.clearStageGpxData(stage.id)
            }
        )
    }

    // Add / Edit Vivencia Dialogs
    if (showAddVivenciaDialog) {
        AddEditVivenciaDialog(
            stageDate = formattedStageDate,
            initialVivencia = null,
            viewModel = viewModel,
            onDismiss = { showAddVivenciaDialog = false },
            onSave = { note, photoUri, dateStr ->
                viewModel.addVivenciaToStage(stage.id, note, photoUri, dateStr)
                showAddVivenciaDialog = false
            }
        )
    }

    if (vivenciaToEdit != null) {
        AddEditVivenciaDialog(
            stageDate = formattedStageDate,
            initialVivencia = vivenciaToEdit,
            viewModel = viewModel,
            onDismiss = { vivenciaToEdit = null },
            onSave = { note, photoUri, dateStr ->
                viewModel.updateVivenciaInStage(
                    stage.id,
                    vivenciaToEdit!!.copy(note = note, photoUri = photoUri, dateStr = dateStr)
                )
                vivenciaToEdit = null
            }
        )
    }

    if (vivenciaToDelete != null) {
        AlertDialog(
            onDismissRequest = { vivenciaToDelete = null },
            title = { Text(viewModel.string("delete_vivencia_title")) },
            text = { Text(viewModel.string("delete_vivencia_confirm")) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteVivenciaFromStage(stage.id, vivenciaToDelete!!.id)
                        vivenciaToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(viewModel.string("delete"))
                }
            },
            dismissButton = {
                TextButton(onClick = { vivenciaToDelete = null }) {
                    Text(viewModel.string("cancel"))
                }
            }
        )
    }

    // Agenda Dialogs (Solo en Viajes)
    if (showAddAgendaDialog) {
        AddAgendaDialog(
            stageId = stage.id,
            viewModel = viewModel,
            onDismiss = { showAddAgendaDialog = false }
        )
    }

    if (selectedAgendaItemForDetail != null) {
        AgendaItemDetailDialog(
            stageId = stage.id,
            item = selectedAgendaItemForDetail!!,
            viewModel = viewModel,
            onDismiss = { selectedAgendaItemForDetail = null },
            onPreviewPhoto = { uri -> previewPhotoUri = uri }
        )
    }

    if (previewPhotoUri != null) {
        FullscreenImageViewerDialog(
            photoUri = previewPhotoUri!!,
            onDismiss = { previewPhotoUri = null },
            onDeletePhoto = if (selectedAgendaItemForDetail != null) {
                {
                    val currentItem = selectedAgendaItemForDetail!!
                    val updatedFiles = currentItem.files.filter { it.uri != previewPhotoUri }
                    val updatedItem = currentItem.copy(files = updatedFiles)
                    viewModel.updateAgendaItem(stage.id, updatedItem)
                    selectedAgendaItemForDetail = updatedItem
                }
            } else null
        )
    }
}

@Composable
fun StageMetricItem(label: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, contentDescription = null, tint = CaminoBlue, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(4.dp))
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun AccommodationCard(
    acc: AccommodationEntity,
    viewModel: CaminoViewModel,
    context: Context
) {
    val roomOptions: List<RoomPriceOption> = remember(acc.roomOptionsJson) {
        viewModel.parseRoomOptions(acc.roomOptionsJson)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = acc.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = CaminoBlue
                )

                var showDeleteAccConfirm by remember { mutableStateOf(false) }

                if (showDeleteAccConfirm) {
                    AlertDialog(
                        onDismissRequest = { showDeleteAccConfirm = false },
                        title = { Text("¿Eliminar alojamiento?", fontWeight = FontWeight.Bold) },
                        text = { Text("¿Seguro que quieres eliminar \"${acc.name}\"?") },
                        confirmButton = {
                            Button(
                                onClick = {
                                    viewModel.deleteAccommodation(acc)
                                    showDeleteAccConfirm = false
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                            ) {
                                Text("Eliminar")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showDeleteAccConfirm = false }) {
                                Text("Cancelar")
                            }
                        }
                    )
                }

                IconButton(
                    onClick = { showDeleteAccConfirm = true },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Eliminar", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                }
            }

            if (acc.address.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Place, contentDescription = null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(acc.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (acc.phone.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Phone, contentDescription = null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(acc.phone, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // Room Options & Prices list
            if (roomOptions.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Tipos de Habitación y Precios:",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = CaminoBlueDark
                )
                Spacer(Modifier.height(4.dp))
                for (opt in roomOptions) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("• ${opt.roomType}", style = MaterialTheme.typography.bodySmall)
                        Text(
                            "${opt.priceEur} €",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = CaminoGreen
                        )
                    }
                }
            }

            if (acc.notes.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = acc.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }

            Spacer(Modifier.height(12.dp))

            // Action Buttons: Open in Google Maps & Call
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Button to open location in Google Maps
                Button(
                    onClick = {
                        val query = if (acc.address.isNotBlank()) acc.address else acc.name
                        val mapUri = Uri.parse("geo:0,0?q=" + Uri.encode(query))
                        val mapIntent = Intent(Intent.ACTION_VIEW, mapUri)
                        try {
                            context.startActivity(mapIntent)
                        } catch (e: Exception) {
                            val webUri = Uri.parse("https://www.google.com/maps/search/?api=1&query=" + Uri.encode(query))
                            context.startActivity(Intent(Intent.ACTION_VIEW, webUri))
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_acc_open_maps"),
                    colors = ButtonDefaults.buttonColors(containerColor = CaminoBlue),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Ver en Mapa", fontSize = 12.sp)
                }

                // Button to Call
                OutlinedButton(
                    onClick = {
                        if (acc.phone.isNotBlank()) {
                            val callIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${acc.phone}"))
                            try {
                                context.startActivity(callIntent)
                            } catch (e: Exception) {
                                Toast.makeText(context, "No se pudo abrir el marcador telefónico", Toast.LENGTH_SHORT).show()
                            }
                        } else {
                            Toast.makeText(context, "No hay teléfono registrado", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_acc_call"),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Llamar", fontSize = 12.sp)
                }
            }
        }
    }
}

// Dialog for manual stage edit (origin, destination, distance, elevation, time, difficulty, date, notes)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditStageDialog(
    stage: StageEntity,
    viewModel: CaminoViewModel? = null,
    isTravel: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (StageEntity) -> Unit
) {
    var stageNumberStr by remember { mutableStateOf(stage.dayNumber.toString()) }
    var origin by remember { mutableStateOf(stage.origin) }
    var destination by remember { mutableStateOf(stage.destination) }
    var dateStr by remember { mutableStateOf(stage.date) }
    var distanceStr by remember { mutableStateOf(stage.distanceKm.toString()) }
    var gainStr by remember { mutableStateOf(stage.elevationGainM.toString()) }
    var lossStr by remember { mutableStateOf(stage.elevationLossM.toString()) }
    var timeStr by remember { mutableStateOf(stage.estimatedTime) }
    var difficulty by remember { mutableStateOf(stage.difficulty) }
    var notes by remember { mutableStateOf(stage.stageNotes) }

    val difficulties = listOf("Fácil", "Moderada", "Difícil", "Muy exigente")
    val editTerm = viewModel?.string("edit_btn") ?: "Modificar"
    val titleTerm = if (isTravel) viewModel?.string("day") ?: "Día" else viewModel?.string("stage_prefix") ?: "Etapa"
    val stageNumberLabel = viewModel?.string(if (isTravel) "day_number_label" else "stage_number_label")
        ?: if (isTravel) "Número de Día" else "Número de Etapa"
    val currentDayNum = stageNumberStr.toIntOrNull() ?: stage.dayNumber

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$editTerm $titleTerm",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f, fill = false)
                )
                OutlinedTextField(
                    value = stageNumberStr,
                    onValueChange = { input ->
                        stageNumberStr = input.filter { it.isDigit() }.take(3)
                    },
                    label = { Text(viewModel?.string("number_abbr") ?: "Nº", maxLines = 1) },
                    placeholder = { Text(stage.dayNumber.toString()) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.width(72.dp)
                )
            }
        },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    TownAutoCompleteField(
                        value = origin,
                        onValueChange = { origin = it },
                        label = "${viewModel?.string("origin") ?: "Origen"} *",
                        placeholder = "Ej. Roncesvalles",
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    TownAutoCompleteField(
                        value = destination,
                        onValueChange = { destination = it },
                        label = "${viewModel?.string("destination") ?: "Destino"} *",
                        placeholder = "Ej. Zubiri",
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    val context = LocalContext.current
                    var showDatePicker by remember { mutableStateOf(false) }

                    if (showDatePicker) {
                        val parsed = try {
                            val formatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
                            LocalDate.parse(dateStr.trim(), formatter)
                        } catch (_: Exception) {
                            try {
                                val sdf = java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.getDefault())
                                val cal = java.util.Calendar.getInstance()
                                val p = sdf.parse(dateStr.trim())
                                if (p != null) {
                                    cal.time = p
                                    LocalDate.of(cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH) + 1, cal.get(java.util.Calendar.DAY_OF_MONTH))
                                } else LocalDate.now()
                            } catch (_: Exception) {
                                LocalDate.now()
                            }
                        }
                        DisposableEffect(Unit) {
                            val dialog = android.app.DatePickerDialog(
                                context,
                                { _, year, month, dayOfMonth ->
                                    val selected = LocalDate.of(year, month + 1, dayOfMonth)
                                    dateStr = selected.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                                    showDatePicker = false
                                },
                                parsed.year,
                                parsed.monthValue - 1,
                                parsed.dayOfMonth
                            )
                            dialog.setOnCancelListener { showDatePicker = false }
                            dialog.setOnDismissListener { showDatePicker = false }
                            dialog.show()
                            onDispose { dialog.dismiss() }
                        }
                    }

                    OutlinedTextField(
                        value = dateStr,
                        onValueChange = { dateStr = it },
                        label = { Text("${viewModel?.string("date") ?: "Fecha de la etapa"} (dd/MM/yyyy)") },
                        placeholder = { Text("Ej. 10/05/2026") },
                        trailingIcon = {
                            IconButton(onClick = { showDatePicker = true }) {
                                Icon(
                                    imageVector = Icons.Default.CalendarToday,
                                    contentDescription = viewModel?.string("date") ?: "Fecha"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = distanceStr,
                            onValueChange = { distanceStr = it },
                            label = { Text("${viewModel?.string("distance") ?: "Distancia"} (km)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = timeStr,
                            onValueChange = { timeStr = it },
                            label = { Text(viewModel?.string("est_time") ?: "Tiempo est.") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = gainStr,
                            onValueChange = { gainStr = it },
                            label = { Text("${viewModel?.string("elevation_gain_short") ?: "Desnivel +"} (m)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = lossStr,
                            onValueChange = { lossStr = it },
                            label = { Text("${viewModel?.string("elevation_loss_short") ?: "Desnivel -"} (m)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                item {
                    Text("${viewModel?.string("difficulty") ?: "Dificultad"}:", style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.height(4.dp))
                    DifficultySelectionGroup(
                        selectedDifficulty = difficulty,
                        onSelectDifficulty = { difficulty = it },
                        viewModel = viewModel
                    )
                }
                item {
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text(viewModel?.string("notes_label") ?: "Consejos / Notas del día") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val toConn = viewModel?.string("to_connector") ?: "a"
                    val stagePfx = if (isTravel) viewModel?.string("day") ?: "Día" else viewModel?.string("stage_prefix") ?: "Etapa"
                    val parsed = stageNumberStr.toIntOrNull() ?: stage.dayNumber
                    val targetDay = if (parsed > 0) parsed else stage.dayNumber
                    onSave(
                        stage.copy(
                            dayNumber = targetDay,
                            origin = origin,
                            destination = destination,
                            date = dateStr,
                            title = "$stagePfx $targetDay: $origin $toConn $destination",
                            distanceKm = distanceStr.toDoubleOrNull() ?: stage.distanceKm,
                            elevationGainM = gainStr.toIntOrNull() ?: stage.elevationGainM,
                            elevationLossM = lossStr.toIntOrNull() ?: stage.elevationLossM,
                            estimatedTime = timeStr,
                            difficulty = difficulty,
                            stageNotes = notes
                        )
                    )
                }
            ) {
                Text(viewModel?.string("save_changes") ?: "Guardar Cambios")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(viewModel?.string("cancel") ?: "Cancelar") }
        }
    )
}

// Dialog for editing Tips of the Day / Resumen del Día
@Composable
fun EditTipsDialog(
    currentTips: String,
    stage: StageEntity? = null,
    isTravel: Boolean = false,
    viewModel: CaminoViewModel? = null,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var tips by remember { mutableStateOf(currentTips) }
    val dialogContext = androidx.compose.ui.platform.LocalContext.current
    val isGeneratingAi by viewModel?.isGeneratingStageGuide?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf(false) }
    val remainingLimitedUses by viewModel?.remainingLimitedAiUses?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf(com.example.data.ai.AiSecurityManager.DAILY_LIMITED_USES) }
    val hasGroqKey by viewModel?.hasGroqApiKeyConfigured?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf(false) }

    var showReplaceConfirmDialog by remember { mutableStateOf(false) }
    var showPasscodeDialog by remember { mutableStateOf(false) }
    var showMissingGroqKeyDialog by remember { mutableStateOf(false) }

    val editTerm = viewModel?.string("edit_btn") ?: "Editar"
    val tipsTitle = if (isTravel) viewModel?.string("trip_tips") ?: "Resumen del Día" else viewModel?.string("stage_tips") ?: "Consejos del Día"

    if (showReplaceConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showReplaceConfirmDialog = false },
            title = {
                Text("¿Reemplazar guía actual?", fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "Ya hay texto en Consejos del Día. Si continúas, la nueva guía generada por IA sustituirá el contenido actual (podrás editarlo antes de guardar).",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showReplaceConfirmDialog = false
                        viewModel?.refreshAiStatus()
                        if (stage != null && viewModel != null) {
                            viewModel.requestAiGeneration(
                                stage = stage,
                                onNeedsPasscode = { showPasscodeDialog = true },
                                onResult = { generated -> tips = generated }
                            )
                        }
                    }
                ) {
                    Text("Reemplazar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showReplaceConfirmDialog = false }) {
                    Text("Cancelar")
                }
            }
        )
    }

    if (showMissingGroqKeyDialog && stage != null && viewModel != null) {
        var groqKeyInput by remember { mutableStateOf("") }
        var groqKeyVisible by remember { mutableStateOf(false) }
        var groqKeyError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showMissingGroqKeyDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Key, contentDescription = null, tint = CaminoBlue)
                    Spacer(Modifier.width(8.dp))
                    Text("Falta la clave API de Groq", fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Introduce tu clave API de Groq para usar la IA. Se guardará cifrada en este dispositivo y no volverá a pedirse.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = groqKeyInput,
                        onValueChange = {
                            groqKeyInput = it
                            groqKeyError = null
                        },
                        label = { Text("Clave API de Groq (gsk_...)") },
                        singleLine = true,
                        visualTransformation = if (groqKeyVisible) {
                            androidx.compose.ui.text.input.VisualTransformation.None
                        } else {
                            androidx.compose.ui.text.input.PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { groqKeyVisible = !groqKeyVisible }) {
                                Icon(
                                    imageVector = if (groqKeyVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (groqKeyVisible) "Ocultar clave" else "Mostrar clave"
                                )
                            }
                        },
                        isError = groqKeyError != null,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (groqKeyError != null) {
                        Text(
                            text = groqKeyError!!,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = groqKeyInput.trim()
                        if (trimmed.isBlank()) {
                            groqKeyError = "Introduce una clave API válida."
                        } else if (!com.example.data.ai.AiSecurityManager.saveGroqApiKey(dialogContext, trimmed)) {
                            groqKeyError = "No se pudo guardar la clave API."
                        } else {
                            viewModel.refreshAiStatus()
                            showMissingGroqKeyDialog = false
                            if (tips.isNotBlank()) {
                                showReplaceConfirmDialog = true
                            } else {
                                viewModel.requestAiGeneration(
                                    stage = stage,
                                    onNeedsPasscode = { showPasscodeDialog = true },
                                    onResult = { generated -> tips = generated }
                                )
                            }
                        }
                    }
                ) {
                    Text("Guardar clave")
                }
            },
            dismissButton = {
                TextButton(onClick = { showMissingGroqKeyDialog = false }) {
                    Text("Cancelar")
                }
            }
        )
    }

    if (showPasscodeDialog && stage != null && viewModel != null) {
        var passwordInput by remember { mutableStateOf("") }
        var passwordVisible by remember { mutableStateOf(false) }
        var passwordError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showPasscodeDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = CaminoBlue)
                    Spacer(Modifier.width(8.dp))
                    Text("Acceso a IA", fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Introduce la contraseña para generar la guía. Usos restantes hoy (clave limitada): $remainingLimitedUses de ${com.example.data.ai.AiSecurityManager.DAILY_LIMITED_USES}. El contador limitado se renueva a las 00:00.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = {
                            passwordInput = it
                            passwordError = null
                        },
                        label = { Text("Contraseña") },
                        singleLine = true,
                        isError = passwordError != null,
                        visualTransformation = if (passwordVisible) {
                            androidx.compose.ui.text.input.VisualTransformation.None
                        } else {
                            androidx.compose.ui.text.input.PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(
                                    imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (passwordVisible) "Ocultar" else "Mostrar"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (passwordError != null) {
                        Text(
                            text = passwordError!!,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val err = viewModel.submitAiPasscodeAndGenerate(stage, passwordInput) { generated ->
                            tips = generated
                        }
                        if (err == null) {
                            showPasscodeDialog = false
                        } else {
                            passwordError = err
                        }
                    }
                ) {
                    Text("Generar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPasscodeDialog = false }) {
                    Text("Cerrar")
                }
            }
        )
    }

    AlertDialog(
        onDismissRequest = { if (!isGeneratingAi) onDismiss() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (isTravel) Icons.AutoMirrored.Filled.Article else Icons.Default.Lightbulb, contentDescription = null, tint = PilgrimYellowDark)
                Spacer(Modifier.width(8.dp))
                Text("$editTerm $tipsTitle")
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (isTravel) "Escribe un resumen o introducción de lo que te espera en la jornada." else "Añade advertencias sobre el terreno, fuentes de agua, sombras o tramos recomendados.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = tips,
                    onValueChange = { tips = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 140.dp, max = 320.dp),
                    singleLine = false,
                    maxLines = Int.MAX_VALUE,
                    placeholder = {
                        Text(if (isTravel) "Escribe aquí el resumen de la jornada (lugares que visitar, planes previstos, expectativas)..." else "Escribe aquí los consejos y notas (texto ilimitado)...")
                    }
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(tips) },
                enabled = !isGeneratingAi
            ) {
                Text(viewModel?.string("save") ?: "Guardar")
            }
        },
        dismissButton = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (!isTravel && stage != null && viewModel != null) {
                    OutlinedButton(
                        onClick = {
                            viewModel.refreshAiStatus()
                            if (!hasGroqKey && !com.example.data.ai.AiSecurityManager.hasGroqApiKey(dialogContext)) {
                                showMissingGroqKeyDialog = true
                            } else if (tips.isNotBlank()) {
                                showReplaceConfirmDialog = true
                            } else {
                                viewModel.requestAiGeneration(
                                    stage = stage,
                                    onNeedsPasscode = { showPasscodeDialog = true },
                                    onResult = { generated -> tips = generated }
                                )
                            }
                        },
                        enabled = !isGeneratingAi,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("btn_generate_ai_guide")
                    ) {
                        if (isGeneratingAi) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            text = "Generar\ncon IA",
                            fontSize = 11.sp,
                            lineHeight = 13.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    enabled = !isGeneratingAi
                ) {
                    Text(viewModel?.string("cancel") ?: "Cancelar")
                }
            }
        }
    )
}

// Dialog for adding accommodation with button room selector: Litera, Individual, Doble, Triple, Personalizable
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddAccommodationDialog(
    stageId: Long,
    viewModel: CaminoViewModel? = null,
    onDismiss: () -> Unit,
    onSave: (name: String, address: String, phone: String, options: List<RoomPriceOption>, notes: String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    val options = remember {
        mutableStateListOf<RoomPriceOption>()
    }

    // Room Type Selector state
    val standardTypes = listOf("Litera", "Individual", "Doble", "Triple", "Personalizable")
    var selectedTypeChoice by remember { mutableStateOf("Litera") }
    var customTypeName by remember { mutableStateOf("") }
    var roomPriceStr by remember { mutableStateOf("15") }
    var typeDropdownExpanded by remember { mutableStateOf(false) }

    fun getRoomTypeLabel(typeKey: String): String = when (typeKey) {
        "Litera" -> viewModel?.string("room_type_bunk") ?: "Litera"
        "Individual" -> viewModel?.string("room_type_single") ?: "Individual"
        "Doble" -> viewModel?.string("room_type_double") ?: "Doble"
        "Triple" -> viewModel?.string("room_type_triple") ?: "Triple"
        "Personalizable" -> viewModel?.string("room_type_custom") ?: "Personalizable"
        else -> typeKey
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(viewModel?.string("add_accommodation") ?: "Añadir Alojamiento") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(viewModel?.string("acc_name_label") ?: "Nombre del Alojamiento *") },
                        placeholder = { Text(viewModel?.string("acc_name_placeholder") ?: "Ej. Albergue u Hotel") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        label = { Text(viewModel?.string("address_label") ?: "Dirección") },
                        placeholder = { Text(viewModel?.string("address_placeholder") ?: "Calle, número o localidad") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it },
                        label = { Text(viewModel?.string("phone_call_label") ?: "Teléfono (para llamar)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                item {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = viewModel?.string("room_types_header") ?: "Tipo de Habitación y Precios:",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = CaminoBlue
                    )
                }

                // Existing room options list
                items(options) { opt ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("• ${opt.roomType}: ${opt.priceEur}€", style = MaterialTheme.typography.bodySmall)
                        IconButton(
                            onClick = { options.remove(opt) },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Eliminar", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                        }
                    }
                }

                // Room Type Selector Button & Menu (Litera, Individual, Doble, Triple, Personalizable)
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(viewModel?.string("add_room_type_title") ?: "Añadir opción de habitación:", style = MaterialTheme.typography.labelSmall)

                        // Selector Button
                        Box {
                            OutlinedButton(
                                onClick = { typeDropdownExpanded = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("btn_select_room_type"),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${viewModel?.string("room_type_label") ?: "Tipo"}: ${getRoomTypeLabel(selectedTypeChoice)}",
                                        fontWeight = FontWeight.Bold,
                                        color = CaminoBlue
                                    )
                                    Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = CaminoBlue)
                                }
                            }

                            DropdownMenu(
                                expanded = typeDropdownExpanded,
                                onDismissRequest = { typeDropdownExpanded = false }
                            ) {
                                standardTypes.forEach { typeOption ->
                                    DropdownMenuItem(
                                        text = { Text(getRoomTypeLabel(typeOption), fontWeight = if (selectedTypeChoice == typeOption) FontWeight.Bold else FontWeight.Normal) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = when (typeOption) {
                                                    "Litera" -> Icons.Default.Bed
                                                    "Individual" -> Icons.Default.Person
                                                    "Doble" -> Icons.Default.Group
                                                    "Triple" -> Icons.Default.Groups
                                                    else -> Icons.Default.EditNote
                                                },
                                                contentDescription = null,
                                                tint = CaminoBlue
                                            )
                                        },
                                        onClick = {
                                            selectedTypeChoice = typeOption
                                            typeDropdownExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        // If "Personalizable" is selected, show custom text input
                        if (selectedTypeChoice == "Personalizable") {
                            OutlinedTextField(
                                value = customTypeName,
                                onValueChange = { customTypeName = it },
                                label = { Text(viewModel?.string("custom_type_label") ?: "Escribe el tipo personalizado") },
                                placeholder = { Text(viewModel?.string("custom_type_placeholder") ?: "Ej. Suite con terraza / Habitación cuádruple") },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("input_custom_room_type")
                            )
                        }

                        // Price and Add Button
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = roomPriceStr,
                                onValueChange = { roomPriceStr = it },
                                label = { Text(viewModel?.string("price_eur_label") ?: "Precio (€)") },
                                placeholder = { Text("€") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )

                            Button(
                                onClick = {
                                    val finalType = if (selectedTypeChoice == "Personalizable") {
                                        customTypeName.ifBlank { viewModel?.string("room_type_custom") ?: "Personalizable" }
                                    } else {
                                        getRoomTypeLabel(selectedTypeChoice)
                                    }
                                    val price = roomPriceStr.toDoubleOrNull() ?: 15.0
                                    options.add(RoomPriceOption(finalType, price))
                                    if (selectedTypeChoice == "Personalizable") {
                                        customTypeName = ""
                                        selectedTypeChoice = "Litera"
                                    }
                                    roomPriceStr = "15"
                                },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = CaminoBlue)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(viewModel?.string("add_btn") ?: "Añadir")
                            }
                        }
                    }
                }

                item {
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text(viewModel?.string("observations_label") ?: "Observaciones (cocina, lavadora, etc.)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onSave(name, address, phone, options.toList(), notes)
                    }
                }
            ) {
                Text(viewModel?.string("save_accommodation") ?: "Guardar Alojamiento")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(viewModel?.string("cancel") ?: "Cancelar") }
        }
    )
}

@Composable
fun StageExpenseSection(
    stage: StageEntity,
    isTravel: Boolean,
    viewModel: CaminoViewModel
) {
    val context = LocalContext.current
    var spentText by remember(stage.id) {
        mutableStateOf(
            if (stage.spentAmount > 0.0) {
                if (stage.spentAmount % 1.0 == 0.0) stage.spentAmount.toInt().toString()
                else String.format(java.util.Locale.US, "%.2f", stage.spentAmount)
            } else ""
        )
    }
    val expensePdfs = remember(stage.expensePdfsJson, stage.expensePdfUri, stage.expensePdfName) {
        viewModel.parseExpensePdfs(stage)
    }

    val pdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                var fileName = "gasto_${stage.dayNumber}.pdf"
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (cursor.moveToFirst() && nameIdx >= 0) {
                        fileName = cursor.getString(nameIdx) ?: fileName
                    }
                }
                val dir = java.io.File(context.filesDir, "expense_pdfs")
                if (!dir.exists()) dir.mkdirs()
                val destFile = java.io.File(dir, "stage_${stage.id}_expense_${System.currentTimeMillis()}.pdf")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    java.io.FileOutputStream(destFile).use { output ->
                        input.copyTo(output)
                    }
                }
                viewModel.addStageExpensePdf(stage.id, fileName, destFile.absolutePath)
                Toast.makeText(context, "PDF adjuntado: $fileName", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Error al subir PDF: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ReceiptLong,
                    contentDescription = null,
                    tint = CaminoBlue,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isTravel) "Gasto en el Día" else "Gasto de la Etapa",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = CaminoBlue
                )
            }

            OutlinedTextField(
                value = spentText,
                onValueChange = { raw ->
                    val filtered = raw.filter { it.isDigit() || it == '.' || it == ',' }
                    spentText = filtered
                    val parsed = filtered.replace(",", ".").toDoubleOrNull() ?: 0.0
                    viewModel.updateStageExpenseAmount(stage.id, parsed)
                },
                label = { Text("Gastado") },
                placeholder = { Text("0.00") },
                suffix = { Text("€") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedButton(
                onClick = { pdfLauncher.launch(arrayOf("application/pdf")) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, CaminoBlue)
            ) {
                Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = CaminoBlue, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Subir un archivo PDF", color = CaminoBlue, fontWeight = FontWeight.Bold)
            }

            if (expensePdfs.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    expensePdfs.forEach { pdfDoc ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = pdfDoc.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                var expensePdfToDelete by remember { mutableStateOf<AttachedFile?>(null) }

                                if (expensePdfToDelete != null) {
                                    val targetPdf = expensePdfToDelete!!
                                    AlertDialog(
                                        onDismissRequest = { expensePdfToDelete = null },
                                        title = { Text("¿Eliminar PDF de gastos?", fontWeight = FontWeight.Bold) },
                                        text = { Text("¿Seguro que quieres eliminar \"${targetPdf.name}\"?") },
                                        confirmButton = {
                                            Button(
                                                onClick = {
                                                    viewModel.removeStageExpensePdf(stage.id, targetPdf.id)
                                                    expensePdfToDelete = null
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                                            ) {
                                                Text("Eliminar")
                                            }
                                        },
                                        dismissButton = {
                                            TextButton(onClick = { expensePdfToDelete = null }) {
                                                Text("Cancelar")
                                            }
                                        }
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        expensePdfToDelete = pdfDoc
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = "Eliminar PDF",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// Dialog for GPX import options
@Composable
fun GpxImportDialog(
    stage: StageEntity,
    onDismiss: () -> Unit,
    onPickFile: () -> Unit,
    onClearData: () -> Unit = {}
) {
    val hasGpx = !stage.gpxTrackJson.isNullOrBlank()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (hasGpx) Icons.Default.Sync else Icons.Default.Route, contentDescription = null, tint = CaminoBlue)
                Spacer(Modifier.width(8.dp))
                Text(if (hasGpx) "Sustituir Archivo GPX" else "Sincronizar GPX de Etapa")
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (hasGpx) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Esta etapa ya cuenta con un archivo GPX registrado (máximo 1 archivo por etapa). Si seleccionas un nuevo archivo, se sustituirá por completo el recorrido anterior.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                } else {
                    Text(
                        text = "Sube tu archivo .GPX grabado durante la ruta. Se actualizarán automáticamente la distancia, desnivel, tiempo y se sincronizará el recorrido en el mapa (máximo 1 archivo GPX por etapa).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Button(
                    onClick = onPickFile,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = CaminoBlue),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(if (hasGpx) Icons.Default.Sync else Icons.Default.FolderOpen, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (hasGpx) "Sustituir por nuevo archivo GPX" else "Seleccionar archivo GPX del dispositivo")
                }

                if (hasGpx) {
                    OutlinedButton(
                        onClick = {
                            onClearData()
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Limpiar Datos")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cerrar") }
        }
    )
}

@Composable
fun AddEditVivenciaDialog(
    stageDate: String,
    initialVivencia: VivenciaItem?,
    viewModel: CaminoViewModel? = null,
    onDismiss: () -> Unit,
    onSave: (note: String, photoUri: String?, dateStr: String) -> Unit
) {
    var noteText by remember { mutableStateOf(initialVivencia?.note ?: "") }
    var photoUri by remember { mutableStateOf<String?>(initialVivencia?.photoUri) }
    var dateStr by remember { mutableStateOf(initialVivencia?.dateStr ?: stageDate) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            photoUri = uri.toString()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AutoStories, contentDescription = null, tint = CaminoBlue)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (initialVivencia == null) viewModel?.string("add_vivencia_title") ?: "Añadir Nueva Vivencia" else viewModel?.string("edit_vivencia_title") ?: "Editar Vivencia",
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Text(
                        text = viewModel?.string("vivencia_desc") ?: "Registra una anécdota, vivencia o recuerdo de la jornada junto con una fotografía.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                item {
                    val context = LocalContext.current
                    var showDatePicker by remember { mutableStateOf(false) }

                    if (showDatePicker) {
                        val parsed = try {
                            val formatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
                            LocalDate.parse(dateStr.trim(), formatter)
                        } catch (_: Exception) {
                            try {
                                val sdf = java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.getDefault())
                                val cal = java.util.Calendar.getInstance()
                                val p = sdf.parse(dateStr.trim())
                                if (p != null) {
                                    cal.time = p
                                    LocalDate.of(cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH) + 1, cal.get(java.util.Calendar.DAY_OF_MONTH))
                                } else LocalDate.now()
                            } catch (_: Exception) {
                                LocalDate.now()
                            }
                        }
                        DisposableEffect(Unit) {
                            val dialog = android.app.DatePickerDialog(
                                context,
                                { _, year, month, dayOfMonth ->
                                    val selected = LocalDate.of(year, month + 1, dayOfMonth)
                                    dateStr = selected.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                                    showDatePicker = false
                                },
                                parsed.year,
                                parsed.monthValue - 1,
                                parsed.dayOfMonth
                            )
                            dialog.setOnCancelListener { showDatePicker = false }
                            dialog.setOnDismissListener { showDatePicker = false }
                            dialog.show()
                            onDispose { dialog.dismiss() }
                        }
                    }

                    OutlinedTextField(
                        value = dateStr,
                        onValueChange = { dateStr = it },
                        label = { Text(viewModel?.string("date_moment_label") ?: "Fecha / Momento") },
                        placeholder = { Text(viewModel?.string("date_moment_placeholder") ?: "Ej. 12/05/2026 o Mañana en el alto") },
                        trailingIcon = {
                            IconButton(onClick = { showDatePicker = true }) {
                                Icon(
                                    imageVector = Icons.Default.CalendarToday,
                                    contentDescription = viewModel?.string("date") ?: "Fecha"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                item {
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        label = { Text(viewModel?.string("vivencia_note_label") ?: "Anotación o recuerdo de la vivencia *") },
                        placeholder = { Text(viewModel?.string("vivencia_note_placeholder") ?: "Escribe aquí lo vivido, anécdotas, sensaciones, compañeros...") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp),
                        maxLines = 10
                    )
                }

                item {
                    Text(viewModel?.string("vivencia_photo_title") ?: "Fotografía de la Vivencia:", style = MaterialTheme.typography.labelSmall)
                    if (!photoUri.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(1.dp, MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                        ) {
                            AsyncImage(
                                model = photoUri,
                                contentDescription = "Foto de vivencia",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )

                            IconButton(
                                onClick = { photoUri = null },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                                    .size(28.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = viewModel?.string("remove_photo_desc") ?: "Quitar foto", tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (photoUri.isNullOrBlank()) viewModel?.string("attach_photo") ?: "Adjuntar Foto" else viewModel?.string("change_photo") ?: "Cambiar Foto")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (noteText.isNotBlank() || !photoUri.isNullOrBlank()) {
                        onSave(noteText, photoUri, dateStr)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = CaminoBlue)
            ) {
                Text(viewModel?.string("save") ?: "Guardar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(viewModel?.string("cancel") ?: "Cancelar") }
        }
    )
}

@Composable
fun StageAttachedFilesSection(
    stage: StageEntity,
    viewModel: CaminoViewModel
) {
    val context = LocalContext.current
    val attachedFiles = remember(stage.attachedFilesJson) {
        viewModel.parseAttachedFiles(stage.attachedFilesJson)
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                var displayName = "Documento"
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (cursor.moveToFirst() && nameIndex != -1) {
                        displayName = cursor.getString(nameIndex) ?: displayName
                    }
                }
                val mimeType = context.contentResolver.getType(uri) ?: "application/octet-stream"
                viewModel.addStageAttachedFile(stage.id, displayName, uri.toString(), mimeType = mimeType)
            } catch (e: Exception) {
                Toast.makeText(context, "No se pudo adjuntar el archivo", Toast.LENGTH_SHORT).show()
            }
        }
    }

    var fileToDeleteFromStage by remember { mutableStateOf<AttachedFile?>(null) }

    if (fileToDeleteFromStage != null) {
        val f = fileToDeleteFromStage!!
        AlertDialog(
            onDismissRequest = { fileToDeleteFromStage = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text("¿Eliminar archivo?")
                }
            },
            text = { Text("¿Estás seguro de que quieres eliminar \"${f.name}\" de los archivos de la etapa?") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.removeStageAttachedFile(stage.id, f.id)
                        fileToDeleteFromStage = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Eliminar")
                }
            },
            dismissButton = {
                TextButton(onClick = { fileToDeleteFromStage = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("stage_attached_files_card"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                ) {
                    Icon(Icons.Default.AttachFile, contentDescription = null, tint = CaminoBlue, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Archivos y Documentos (${attachedFiles.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = CaminoBlue
                    )
                }

                FilledTonalButton(
                    onClick = { filePickerLauncher.launch(arrayOf("*/*")) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                ) {
                    Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Subir archivo", fontSize = 12.sp, maxLines = 1)
                }
            }

            if (attachedFiles.isEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Sube billetes, reservas de albergue, tracks o documentos para esta etapa.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    attachedFiles.forEach { file ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable {
                                            try {
                                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                                    setDataAndType(Uri.parse(file.uri), file.mimeType.ifBlank { "*/*" })
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                context.startActivity(intent)
                                            } catch (e: Exception) {
                                                try {
                                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                        type = file.mimeType.ifBlank { "*/*" }
                                                        putExtra(Intent.EXTRA_STREAM, Uri.parse(file.uri))
                                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                    }
                                                    context.startActivity(Intent.createChooser(shareIntent, "Compartir o Abrir: ${file.name}"))
                                                } catch (_: Exception) {
                                                    Toast.makeText(context, "Archivo disponible en tu dispositivo: ${file.name}", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        }
                                ) {
                                    Icon(
                                        imageVector = if (file.name.endsWith(".pdf", ignoreCase = true))
                                            Icons.Default.PictureAsPdf
                                        else if (file.name.endsWith(".gpx", ignoreCase = true))
                                            Icons.Default.Route
                                        else if (file.mimeType.startsWith("image/"))
                                            Icons.Default.Image
                                        else
                                            Icons.AutoMirrored.Filled.InsertDriveFile,
                                        contentDescription = null,
                                        tint = if (file.name.endsWith(".gpx", ignoreCase = true)) CaminoGreen else CaminoBlue,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = file.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "Pulsa para abrir el documento",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = { fileToDeleteFromStage = file },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = "Eliminar archivo",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------
// COMPONENTES DE LA AGENDA DEL DÍA (Exclusivo Perfil Viajes)
// -------------------------------------------------------------

@Composable
fun AgendaSectionCard(
    agendaItems: List<AgendaItem>,
    onAddClick: () -> Unit,
    onItemClick: (AgendaItem) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("stage_agenda_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Schedule,
                        contentDescription = null,
                        tint = CaminoBlue,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Agenda del Día (${agendaItems.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = CaminoBlue
                    )
                }

                FilledTonalButton(
                    onClick = onAddClick,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Añadir a la Agenda", fontSize = 12.sp)
                }
            }

            Spacer(Modifier.height(10.dp))

            if (agendaItems.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No hay actividades agendadas aún. Pulsa en 'Añadir a la Agenda' para planificar visitas y horarios de hoy.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                val sorted = remember(agendaItems) { agendaItems.sortedBy { it.time } }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    sorted.forEach { item ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onItemClick(item) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    // Hora Badge
                                    Surface(
                                        color = PilgrimYellow.copy(alpha = 0.25f),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = item.time,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = PilgrimYellowDark,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }

                                    Spacer(Modifier.width(10.dp))

                                    // Título
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )

                                    if (item.files.isNotEmpty()) {
                                        Spacer(Modifier.width(6.dp))
                                        Icon(
                                            Icons.Default.AttachFile,
                                            contentDescription = null,
                                            tint = CaminoBlue,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }

                                Icon(
                                    Icons.Default.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AddAgendaDialog(
    stageId: Long,
    viewModel: CaminoViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var time by remember { mutableStateOf("09:00") }
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var attachedFiles by remember { mutableStateOf<List<AttachedFile>>(emptyList()) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                var displayName = "Documento"
                var sizeBytes = 0L
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                    if (cursor.moveToFirst()) {
                        if (nameIdx != -1) displayName = cursor.getString(nameIdx) ?: displayName
                        if (sizeIdx != -1) sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
                val mimeType = context.contentResolver.getType(uri) ?: "application/octet-stream"
                val newFile = AttachedFile(
                    id = java.util.UUID.randomUUID().toString(),
                    name = displayName,
                    uri = uri.toString(),
                    mimeType = mimeType,
                    sizeBytes = sizeBytes
                )
                attachedFiles = attachedFiles + newFile
            } catch (_: Exception) {
                Toast.makeText(context, "No se pudo adjuntar el archivo", Toast.LENGTH_SHORT).show()
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Event, contentDescription = null, tint = CaminoBlue)
                Spacer(Modifier.width(8.dp))
                Text("Añadir a la Agenda")
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Selector de Hora
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Hora del evento:", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)

                    OutlinedButton(
                        onClick = {
                            val parts = time.split(":")
                            val initH = parts.getOrNull(0)?.toIntOrNull() ?: 9
                            val initM = parts.getOrNull(1)?.toIntOrNull() ?: 0
                            TimePickerDialog(context, { _, hourOfDay, minute ->
                                time = String.format("%02d:%02d", hourOfDay, minute)
                            }, initH, initM, true).show()
                        },
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.AccessTime, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(time, fontWeight = FontWeight.Bold)
                    }
                }

                // Título
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Título de la actividad *") },
                    placeholder = { Text("Ej. Visita al museo, Comida, Traslado...") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                // Descripción multilínea (ilimitada)
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Descripción") },
                    placeholder = { Text("Detalles, direcciones, notas (texto ilimitado)...") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 100.dp),
                    singleLine = false,
                    maxLines = Int.MAX_VALUE
                )

                // Botón Añadir Documento/Foto
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Archivos (${attachedFiles.size}):", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)

                    FilledTonalButton(
                        onClick = { filePickerLauncher.launch(arrayOf("*/*")) },
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Añadir Documento/Foto", fontSize = 11.sp)
                    }
                }

                // Lista de archivos seleccionados
                if (attachedFiles.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        attachedFiles.forEach { file ->
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    val isImg = isImageAttached(file)
                                    Icon(
                                        if (isImg) Icons.Default.Image else Icons.Default.AttachFile,
                                        contentDescription = null,
                                        tint = CaminoBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = file.name,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { attachedFiles = attachedFiles.filter { it.id != file.id } },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "Eliminar", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isBlank()) {
                        Toast.makeText(context, "Por favor escribe un título", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    val item = AgendaItem(
                        time = time,
                        title = title.trim(),
                        description = description.trim(),
                        files = attachedFiles
                    )
                    viewModel.addAgendaItem(stageId, item)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = CaminoBlue)
            ) {
                Text("Guardar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

@Composable
fun AgendaItemDetailDialog(
    stageId: Long,
    item: AgendaItem,
    viewModel: CaminoViewModel,
    onDismiss: () -> Unit,
    onPreviewPhoto: (String) -> Unit
) {
    val context = LocalContext.current
    var isEditing by remember { mutableStateOf(false) }
    var editTime by remember(item) { mutableStateOf(item.time) }
    var editTitle by remember(item) { mutableStateOf(item.title) }
    var editDescription by remember(item) { mutableStateOf(item.description) }
    var editFiles by remember(item) { mutableStateOf(item.files) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                var displayName = "Documento"
                var sizeBytes = 0L
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                    if (cursor.moveToFirst()) {
                        if (nameIdx != -1) displayName = cursor.getString(nameIdx) ?: displayName
                        if (sizeIdx != -1) sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
                val mimeType = context.contentResolver.getType(uri) ?: "application/octet-stream"
                val newFile = AttachedFile(
                    id = java.util.UUID.randomUUID().toString(),
                    name = displayName,
                    uri = uri.toString(),
                    mimeType = mimeType,
                    sizeBytes = sizeBytes
                )
                editFiles = editFiles + newFile
            } catch (_: Exception) {
                Toast.makeText(context, "No se pudo adjuntar el archivo", Toast.LENGTH_SHORT).show()
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Eliminar evento") },
            text = { Text("¿Estás seguro de que quieres eliminar \"${item.title}\" de la agenda?") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteAgendaItem(stageId, item.id)
                        showDeleteConfirm = false
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Eliminar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancelar")
                }
            }
        )
    }

    var fileToDelete by remember { mutableStateOf<AttachedFile?>(null) }

    if (fileToDelete != null) {
        val target = fileToDelete!!
        val isImg = isImageAttached(target)
        AlertDialog(
            onDismissRequest = { fileToDelete = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text(if (isImg) "¿Eliminar foto?" else "¿Eliminar archivo?")
                }
            },
            text = {
                Text(
                    if (isImg) "¿Estás seguro de que deseas eliminar esta foto de la actividad?"
                    else "¿Estás seguro de que deseas eliminar \"${target.name}\" de la actividad?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val remaining = editFiles.filter { it.id != target.id }
                        editFiles = remaining
                        val updated = item.copy(
                            time = editTime,
                            title = editTitle,
                            description = editDescription,
                            files = remaining
                        )
                        viewModel.updateAgendaItem(stageId, updated)
                        fileToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Eliminar")
                }
            },
            dismissButton = {
                TextButton(onClick = { fileToDelete = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.85f),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Filled.EventNote, contentDescription = null, tint = CaminoBlue, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isEditing) "Editar Evento" else "Detalle de Agenda",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = CaminoBlue
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!isEditing) {
                            IconButton(onClick = { showDeleteConfirm = true }) {
                                Icon(Icons.Default.Delete, contentDescription = "Eliminar", tint = MaterialTheme.colorScheme.error)
                            }
                            IconButton(onClick = { isEditing = true }) {
                                Icon(Icons.Default.Edit, contentDescription = "Editar", tint = CaminoBlue)
                            }
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "Cerrar")
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

                // Scrollable content
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (!isEditing) {
                        // MODO LECTURA
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                color = PilgrimYellow.copy(alpha = 0.25f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Default.AccessTime, contentDescription = null, tint = PilgrimYellowDark, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = item.time,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = PilgrimYellowDark
                                    )
                                }
                            }
                        }

                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        Column {
                            Text(
                                text = "Descripción:",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                            if (item.description.isNotBlank()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = item.description,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            } else {
                                Text(
                                    text = "Sin descripción adicional.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // Archivos y fotos
                        val images = item.files.filter { isImageAttached(it) }
                        val otherFiles = item.files.filter { it !in images }

                        if (images.isNotEmpty()) {
                            Text(
                                text = "Fotos adjuntas (Toca una foto para ampliarla):",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(images) { imgFile ->
                                    Card(
                                        modifier = Modifier
                                            .size(105.dp)
                                            .clickable { onPreviewPhoto(imgFile.uri) },
                                        shape = RoundedCornerShape(10.dp),
                                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                                    ) {
                                        Box(modifier = Modifier.fillMaxSize()) {
                                            AsyncImage(
                                                model = imgFile.uri,
                                                contentDescription = imgFile.name,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            Surface(
                                                color = Color.Black.copy(alpha = 0.5f),
                                                shape = CircleShape,
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(4.dp)
                                                    .size(22.dp)
                                            ) {
                                                Icon(
                                                    Icons.Default.ZoomIn,
                                                    contentDescription = "Ampliar",
                                                    tint = Color.White,
                                                    modifier = Modifier.padding(3.dp)
                                                )
                                            }

                                            // Botón de eliminar en la miniatura con confirmación
                                            Surface(
                                                color = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                                                shape = CircleShape,
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(4.dp)
                                                    .size(26.dp)
                                                    .clickable { fileToDelete = imgFile }
                                            ) {
                                                Icon(
                                                    Icons.Default.Delete,
                                                    contentDescription = "Eliminar foto",
                                                    tint = Color.White,
                                                    modifier = Modifier.padding(5.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (otherFiles.isNotEmpty()) {
                            Text(
                                text = "Documentos adjuntos:",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                otherFiles.forEach { file ->
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clickable {
                                                        try {
                                                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                                                setDataAndType(Uri.parse(file.uri), file.mimeType.ifBlank { "*/*" })
                                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                            }
                                                            context.startActivity(intent)
                                                        } catch (_: Exception) {
                                                            Toast.makeText(context, "No se pudo abrir el archivo", Toast.LENGTH_SHORT).show()
                                                        }
                                                    },
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Icons.AutoMirrored.Filled.InsertDriveFile, contentDescription = null, tint = CaminoBlue, modifier = Modifier.size(20.dp))
                                                Spacer(Modifier.width(8.dp))
                                                Text(file.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                                            }

                                            IconButton(
                                                onClick = { fileToDelete = file },
                                                modifier = Modifier.size(26.dp)
                                            ) {
                                                Icon(Icons.Default.Delete, contentDescription = "Eliminar archivo", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // MODO EDICIÓN
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Hora:", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                            OutlinedButton(
                                onClick = {
                                    val parts = editTime.split(":")
                                    val initH = parts.getOrNull(0)?.toIntOrNull() ?: 9
                                    val initM = parts.getOrNull(1)?.toIntOrNull() ?: 0
                                    TimePickerDialog(context, { _, hourOfDay, minute ->
                                        editTime = String.format("%02d:%02d", hourOfDay, minute)
                                    }, initH, initM, true).show()
                                },
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Default.AccessTime, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(editTime, fontWeight = FontWeight.Bold)
                            }
                        }

                        OutlinedTextField(
                            value = editTitle,
                            onValueChange = { editTitle = it },
                            label = { Text("Título de la actividad *") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )

                        OutlinedTextField(
                            value = editDescription,
                            onValueChange = { editDescription = it },
                            label = { Text("Descripción") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 120.dp),
                            singleLine = false,
                            maxLines = Int.MAX_VALUE
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Archivos y Fotos (${editFiles.size}):", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)

                            FilledTonalButton(
                                onClick = { filePickerLauncher.launch(arrayOf("*/*")) },
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Añadir Documento/Foto", fontSize = 11.sp)
                            }
                        }

                        // Opción de eliminar cada archivo individualmente (papelera)
                        if (editFiles.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                editFiles.forEach { file ->
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            val isImg = isImageAttached(file)
                                            if (isImg) {
                                                AsyncImage(
                                                    model = file.uri,
                                                    contentDescription = null,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier
                                                        .size(36.dp)
                                                        .clip(RoundedCornerShape(4.dp))
                                                )
                                            } else {
                                                Icon(Icons.AutoMirrored.Filled.InsertDriveFile, contentDescription = null, tint = CaminoBlue, modifier = Modifier.size(24.dp))
                                            }
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = file.name,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            IconButton(
                                                onClick = { fileToDelete = file }
                                            ) {
                                                Icon(Icons.Default.Delete, contentDescription = "Eliminar archivo", tint = MaterialTheme.colorScheme.error)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Botones al editar
                if (isEditing) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { isEditing = false }) {
                            Text("Cancelar")
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = {
                                if (editTitle.isBlank()) {
                                    Toast.makeText(context, "Por favor escribe un título", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }
                                val updated = item.copy(
                                    time = editTime,
                                    title = editTitle.trim(),
                                    description = editDescription.trim(),
                                    files = editFiles
                                )
                                viewModel.updateAgendaItem(stageId, updated)
                                isEditing = false
                                onDismiss()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = CaminoBlue)
                        ) {
                            Text("Guardar Cambios")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FullscreenImageViewerDialog(
    photoUri: String,
    onDismiss: () -> Unit,
    onDeletePhoto: (() -> Unit)? = null
) {
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text("¿Eliminar foto?")
                }
            },
            text = { Text("¿Estás seguro de que deseas eliminar esta foto de la actividad?") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDeletePhoto?.invoke()
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Eliminar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancelar")
                }
            }
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.96f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 5f)
                            offset = if (scale > 1f) offset + pan else Offset.Zero
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = photoUri,
                    contentDescription = "Foto ampliada",
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y
                        ),
                    contentScale = ContentScale.Fit
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onDeletePhoto != null) {
                    IconButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), CircleShape)
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = "Eliminar foto", tint = MaterialTheme.colorScheme.error)
                    }
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), CircleShape)
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = Color.White)
                }
            }

            Surface(
                color = Color.Black.copy(alpha = 0.5f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    text = "Pellizca con dos dedos para hacer zoom",
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }
    }
}

private fun isImageAttached(file: AttachedFile): Boolean {
    val mime = file.mimeType.lowercase()
    val name = file.name.lowercase()
    val uri = file.uri.lowercase()
    return mime.startsWith("image/") ||
            name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".png") || name.endsWith(".webp") ||
            uri.contains(".jpg") || uri.contains(".jpeg") || uri.contains(".png")
}
