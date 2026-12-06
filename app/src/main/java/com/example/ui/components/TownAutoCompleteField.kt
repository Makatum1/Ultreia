package com.example.ui.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.data.geo.PlaceCandidate
import com.example.ui.screens.TownCoordinates
import com.example.ui.theme.CaminoBlue
import kotlinx.coroutines.delay
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TownAutoCompleteField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String = "",
    modifier: Modifier = Modifier,
    context: Context = LocalContext.current
) {
    var expanded by remember { mutableStateOf(false) }
    var dismissedByUser by remember { mutableStateOf(false) }
    var nearMeEnabled by remember { mutableStateOf(false) }
    var suggestions by remember { mutableStateOf<List<PlaceCandidate>>(emptyList()) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isSearching by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val granted = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        nearMeEnabled = granted
        if (!granted) {
            statusMessage = "Permiso de ubicación denegado para buscar cerca de ti."
        }
    }

    // LaunchedEffect cancela automáticamente la petición anterior si el usuario escribe rápido
    LaunchedEffect(value, nearMeEnabled) {
        val trimmed = value.trim()
        if (trimmed.length >= 2 && !dismissedByUser) {
            delay(280)
            isSearching = true
            val (biasLat, biasLon) = if (nearMeEnabled) readLastLocation(context) else (null to null)
            val outcome = TownCoordinates.searchPlacesAsync(
                query = trimmed,
                context = context,
                biasLat = biasLat,
                biasLon = biasLon
            )
            isSearching = false
            suggestions = outcome.places
            statusMessage = outcome.statusMessage
            if (!dismissedByUser) {
                expanded = outcome.places.isNotEmpty() &&
                    !outcome.places.any { it.displayName.equals(trimmed, ignoreCase = true) }
            }
        } else {
            isSearching = false
            suggestions = emptyList()
            statusMessage = null
            expanded = false
        }
    }

    Column(modifier = modifier) {
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { /* controlado por el texto */ }
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = {
                    dismissedByUser = false
                    onValueChange(it)
                },
                label = { Text(label) },
                placeholder = { Text(placeholder) },
                singleLine = true,
                trailingIcon = {
                    if (isSearching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = {
                        dismissedByUser = true
                        expanded = false
                        keyboardController?.hide()
                        focusManager.clearFocus()
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .menuAnchor(MenuAnchorType.PrimaryEditable, enabled = true)
            )

            if (suggestions.isNotEmpty()) {
                ExposedDropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                    modifier = Modifier.widthIn(max = 340.dp)
                ) {
                    suggestions.take(6).forEach { place ->
                        val selectedText = if (place.locality.isNotBlank() && place.locality != "Diccionario local") {
                            "${place.displayName}, ${place.locality}"
                        } else {
                            place.displayName
                        }
                        val distText = place.distanceKm?.let { d ->
                            if (d < 1.0) String.format(Locale.getDefault(), "%.0f m", d * 1000.0)
                            else String.format(Locale.getDefault(), "%.1f km", d)
                        }
                        val metaLine = listOfNotNull(
                            place.placeType.takeIf { it.isNotBlank() },
                            place.locality.takeIf { it.isNotBlank() },
                            distText
                        ).joinToString(" · ")

                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        text = place.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (metaLine.isNotBlank()) {
                                        Text(
                                            text = metaLine,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.LocationOn,
                                    contentDescription = null,
                                    tint = CaminoBlue,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                dismissedByUser = true
                                onValueChange(selectedText)
                                expanded = false
                                keyboardController?.hide()
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            FilterChip(
                selected = nearMeEnabled,
                onClick = {
                    val hasFine = ContextCompat.checkSelfPermission(
                        context, Manifest.permission.ACCESS_FINE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED
                    val hasCoarse = ContextCompat.checkSelfPermission(
                        context, Manifest.permission.ACCESS_COARSE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED
                    if (hasFine || hasCoarse) {
                        nearMeEnabled = !nearMeEnabled
                    } else {
                        locationPermissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                },
                label = { Text("Cerca de mí", fontSize = 11.sp) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.MyLocation,
                        contentDescription = "Buscar cerca de mi posición",
                        modifier = Modifier.size(14.dp)
                    )
                },
                modifier = Modifier.height(28.dp)
            )

            if (!statusMessage.isNullOrBlank()) {
                Text(
                    text = statusMessage!!,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
    }
}

private fun readLastLocation(context: Context): Pair<Double?, Double?> {
    return try {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val gps = lm?.getLastKnownLocation(LocationManager.GPS_PROVIDER)
        val net = lm?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        val best = gps ?: net
        if (best != null) best.latitude to best.longitude else null to null
    } catch (_: SecurityException) {
        null to null
    }
}
