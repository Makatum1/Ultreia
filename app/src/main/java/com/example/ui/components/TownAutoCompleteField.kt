package com.example.ui.components

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.geo.PlaceCandidate
import com.example.ui.screens.TownCoordinates
import com.example.ui.theme.CaminoBlue
import kotlinx.coroutines.delay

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
    var hasUserEdited by remember { mutableStateOf(false) }
    var suggestions by remember { mutableStateOf<List<PlaceCandidate>>(emptyList()) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isSearching by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    // LaunchedEffect cancela automáticamente la petición anterior si el usuario escribe rápido
    LaunchedEffect(value, hasUserEdited) {
        val trimmed = value.trim()
        if (hasUserEdited && trimmed.length >= 2 && !dismissedByUser) {
            delay(280)
            isSearching = true
            val outcome = TownCoordinates.searchPlacesAsync(
                query = trimmed,
                context = context
            )
            isSearching = false
            suggestions = outcome.places
            statusMessage = outcome.statusMessage
            if (!dismissedByUser) {
                expanded = outcome.places.isNotEmpty()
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
                    hasUserEdited = true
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
                    suggestions.take(8).forEach { place ->
                        val selectedText = if (place.locality.isNotBlank() && place.locality != "Diccionario local") {
                            "${place.displayName}, ${place.locality}"
                        } else {
                            place.displayName
                        }
                        val metaLine = listOfNotNull(
                            place.placeType.takeIf { it.isNotBlank() },
                            place.locality.takeIf { it.isNotBlank() }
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
                                TownCoordinates.rememberPlaceCoordinates(selectedText, place.lat, place.lon, context)
                                TownCoordinates.rememberPlaceCoordinates(place.displayName, place.lat, place.lon, context)
                                onValueChange(place.displayName)
                                expanded = false
                                keyboardController?.hide()
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        if (!statusMessage.isNullOrBlank()) {
            Text(
                text = statusMessage!!,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp, start = 4.dp)
            )
        }
    }
}
