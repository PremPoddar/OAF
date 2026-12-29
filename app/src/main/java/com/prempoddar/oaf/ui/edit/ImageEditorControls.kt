package com.prempoddar.oaf.ui.edit

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Interests
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PhotoSizeSelectLarge
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.prempoddar.oaf.R
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.prempoddar.oaf.ui.design.Haptics
import com.prempoddar.oaf.ui.design.sliding
import com.prempoddar.oaf.ui.design.tap
import kotlinx.coroutines.withTimeoutOrNull

/** Every editing tool, in the order shown in the bottom rail. */
enum class EditorTool(@StringRes val labelRes: Int, val icon: ImageVector) {
    CROP(R.string.editor_crop, Icons.Rounded.Crop),
    ADJUST(R.string.editor_adjust, Icons.Rounded.Tune),
    FILTERS(R.string.editor_filters, Icons.Rounded.AutoAwesome),
    DRAW(R.string.editor_draw, Icons.Rounded.Brush),
    BLUR(R.string.editor_blur, Icons.Rounded.BlurOn),
    SHAPE(R.string.editor_shape, Icons.Rounded.Interests),
    FRAME(R.string.editor_frame, Icons.Rounded.CropFree),
    RESIZE(R.string.editor_resize, Icons.Rounded.PhotoSizeSelectLarge),
    METADATA(R.string.editor_metadata, Icons.Rounded.Info),
    MORE(R.string.common_more, Icons.Rounded.MoreHoriz),
}

/** Close, undo, redo, hold to compare and save, all on one line. */
@Composable
fun EditorTopBar(
    canUndo: Boolean,
    canRedo: Boolean,
    canCompare: Boolean,
    comparing: Boolean,
    saveEnabled: Boolean,
    onClose: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onCompareChange: (Boolean) -> Unit,
    onSave: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(start = 4.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = tap(onClose)) { Icon(Icons.Rounded.Close, stringResource(R.string.editor_close_editor)) }
            Spacer(Modifier.weight(1f))
            IconButton(enabled = canUndo, onClick = tap(onUndo)) { Icon(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.common_undo)) }
            IconButton(enabled = canRedo, onClick = tap(onRedo)) { Icon(Icons.AutoMirrored.Rounded.Redo, stringResource(R.string.editor_redo)) }
            HoldButton(canCompare, comparing, onCompareChange)
            Button(
                onClick = tap(onSave), enabled = saveEnabled,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                modifier = Modifier.padding(start = 4.dp),
            ) { Text(stringResource(R.string.common_save)) }
        }
    }
}

/** Tap to toggle the picture before any edits; holding it shows the original until released. */
@Composable
fun HoldButton(enabled: Boolean, active: Boolean, onChange: (Boolean) -> Unit) {
    val s = MaterialTheme.colorScheme
    val compareDesc = stringResource(R.string.editor_compare_desc)
    val compareLabel = stringResource(R.string.editor_compare)
    val showingOriginal = stringResource(R.string.editor_showing_original)
    val latestActive by rememberUpdatedState(active)
    val change by rememberUpdatedState(onChange)
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .background(if (active) s.primaryContainer else Color.Transparent)
            .alpha(if (enabled) 1f else 0.38f)
            .then(
                if (enabled) Modifier.pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown()
                        val before = latestActive
                        val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            waitForUpOrCancellation()
                        }
                        if (up != null) {
                            change(!latestActive)
                            Haptics.tap()
                        } else if (currentEvent.changes.any { it.pressed }) {
                            change(true)
                            Haptics.tap()
                            waitForUpOrCancellation()
                            change(before)
                        }
                    }
                } else Modifier,
            )
            .semantics {
                contentDescription = compareDesc
                role = Role.Button
                if (enabled) {
                    onClick(label = compareLabel) {
                        Haptics.tap()
                        change(!latestActive)
                        true
                    }
                } else disabled()
                if (active) stateDescription = showingOriginal
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Compare, null, tint = if (active) s.primary else s.onSurfaceVariant)
    }
}

/** Equal-width tool buttons that scroll sideways when the screen is narrow. */
@Composable
fun EditorToolRail(selected: EditorTool, onSelect: (EditorTool) -> Unit, modifier: Modifier = Modifier, navPadding: Boolean = true) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier) {
        Row(
            Modifier.fillMaxWidth()
                .then(if (navPadding) Modifier.navigationBarsPadding() else Modifier)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            EditorTool.entries.forEach { tool ->
                val on = tool == selected
                val s = MaterialTheme.colorScheme
                Column(
                    Modifier.width(68.dp).clip(RoundedCornerShape(18.dp))
                        .clickable { if (!on) { Haptics.select(); onSelect(tool) } }
                        .background(if (on) s.secondaryContainer else Color.Transparent)
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(tool.icon, null, tint = if (on) s.onSecondaryContainer else s.onSurfaceVariant, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(
                        stringResource(tool.labelRes), style = MaterialTheme.typography.labelSmall,
                        color = if (on) s.onSecondaryContainer else s.onSurfaceVariant, maxLines = 1,
                    )
                }
            }
        }
    }
}

/** Compact tool panel; it scrolls inside its own height cap so the preview keeps its room. */
@Composable
fun OptionsDock(modifier: Modifier = Modifier, roundedTop: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val shape: Shape = if (roundedTop) RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp) else RectangleShape
    Surface(modifier = modifier, shape = shape, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            content = content,
        )
    }
}

/** One slider with its label and current value on the same line, and a slim track below. */
@Composable
fun EditorSlider(
    label: String, value: Float, range: ClosedFloatingPointRange<Float>, valueText: String,
    modifier: Modifier = Modifier, onChange: (Float) -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = value, onValueChange = sliding(range, onChange), valueRange = range,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
    }
}

/** A single row of evenly spaced choices that scrolls sideways instead of wrapping. */
@Composable
fun <T> EditorChoiceRow(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (value, label) ->
            val on = value == selected
            Surface(
                onClick = { if (!on) Haptics.select(); onSelect(value) },
                shape = RoundedCornerShape(14.dp),
                color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
                contentColor = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Text(
                    label, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
fun EditorActionRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** The main action in a panel; tonal buttons are for the quieter secondary actions. */
@Composable
fun EditorButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    icon: ImageVector? = null, tonal: Boolean = false,
) {
    val shape = RoundedCornerShape(22.dp)
    val padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
    val content: @Composable RowScope.() -> Unit = {
        if (icon != null) {
            Icon(icon, null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (tonal) {
        FilledTonalButton(tap(onClick), modifier.defaultMinSize(minHeight = 40.dp), enabled = enabled, shape = shape, contentPadding = padding, content = content)
    } else {
        Button(tap(onClick), modifier.defaultMinSize(minHeight = 40.dp), enabled = enabled, shape = shape, contentPadding = padding, content = content)
    }
}

@Composable
fun EditorHint(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
    )
}

@Composable
fun EditorIconButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, iconModifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(40.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClickLabel = label, onClick = tap(onClick)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = iconModifier.size(20.dp)) }
}
