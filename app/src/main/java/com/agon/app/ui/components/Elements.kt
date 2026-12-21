package com.agon.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.agon.app.R
import com.agon.app.ui.theme.Ocean

val palette: ColorScheme @Composable get() = MaterialTheme.colorScheme
val type: Typography @Composable get() = MaterialTheme.typography
val isNight: Boolean @Composable get() = palette.background.luminance() < .5f
val windowWidth: Dp @Composable get() = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
val compactText: Boolean @Composable get() = minOf(windowWidth.value, 620f) / LocalDensity.current.fontScale < 348f
val cardShape = RoundedCornerShape(21.dp)
val softShadow = Color(0x361B2F5F)
val blueGlass = Brush.verticalGradient(listOf(Color(0xFF1675E0), Color(0xFF045DDA)))
val glassRim = Brush.verticalGradient(listOf(Color(0x60FFFFFF), Color(0x10FFFFFF)))

data class Art(val image: Int, val title: String, val accent: Color, val tint: Color, val scale: Float = 0.69f)
val artwork = listOf(
    Art(R.drawable.habit_water, "Water", Color(0xFF1187FC), Color(0xFFE3F3FF), .64f),
    Art(R.drawable.habit_shoe, "Sneaker", Color(0xFF20C287), Color(0xFFE1F8EE), .78f),
    Art(R.drawable.habit_book, "Book", Color(0xFFFF9030), Color(0xFFFFF0DE), .74f),
    Art(R.drawable.habit_lotus, "Lotus", Color(0xFFA165F5), Color(0xFFF3EAFF), .74f),
    Art(R.drawable.habit_weight, "Dumbbell", Color(0xFFFF5864), Color(0xFFFFE7EA)),
    Art(R.drawable.habit_moon, "Moon", Color(0xFFF0AE13), Color(0xFFFFF4D6)),
    Art(R.drawable.habit_sprout, "Sprout", Color(0xFF49BB55), Color(0xFFE7F8DD)),
    Art(R.drawable.habit_heart, "Heart", Color(0xFFFC5984), Color(0xFFFFE6EE)),
    Art(R.drawable.habit_pencil, "Pencil", Color(0xFF467BFF), Color(0xFFE5EDFF)),
    Art(R.drawable.habit_flame, "Flame", Color(0xFFFF7535), Color(0xFFFFEBDD)),
    Art(R.drawable.habit_clock, "Clock", Color(0xFF3085FB), Color(0xFFE0F0FF)),
    Art(R.drawable.habit_apple, "Apple", Color(0xFFFF5147), Color(0xFFFFE8E3)),
    Art(R.drawable.habit_coffee, "Coffee", Color(0xFFA36E51), Color(0xFFF2E7DC)),
    Art(R.drawable.habit_headphones, "Headphones", Color(0xFF8B71EF), Color(0xFFEEE9FF)),
    Art(R.drawable.habit_soccer, "Football", Color(0xFF4B87DF), Color(0xFFE2EDFF)),
    Art(R.drawable.habit_target, "Bullseye", Color(0xFFFF7043), Color(0xFFFFEDE3)),
    Art(R.drawable.habit_brain, "Brain", Color(0xFFF9759D), Color(0xFFFFE8EF)),
    Art(R.drawable.habit_sun, "Sun", Color(0xFFF8AC05), Color(0xFFFFF4CF)),
)

@Composable
fun HabitBadge(icon: Int, size: Dp = 48.dp) {
    val art = artwork[icon]
    val tint = if (palette.surface.luminance() > .5f) art.tint else art.accent.copy(alpha = .18f)
    Box(Modifier.size(size).background(tint, RoundedCornerShape(size * .31f)), contentAlignment = Alignment.Center) {
        Image(painterResource(art.image), null, Modifier.size(size * art.scale))
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val top = if (isNight) Color(0x09FFFFFF) else Color.White
    val edge = if (isNight) Color(0x1AFFFFFF) else Color(0x05153267)
    Column(modifier.fillMaxWidth().shadow(4.dp, cardShape, ambientColor = softShadow, spotColor = softShadow)
        .clip(cardShape).background(palette.surface).background(Brush.verticalGradient(listOf(top, top.copy(alpha = 0f))))
        .border(.7.dp, Brush.verticalGradient(listOf(edge, edge.copy(alpha = edge.alpha * .3f))), cardShape)
        .then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)), content = content)
}

@Composable
fun PageTitle(title: String, subtitle: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    val compact = compactText
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, start = 2.dp, end = 1.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, Modifier.semantics { heading() }, style = if (compact) type.headlineMedium else type.displayMedium, color = palette.onBackground)
            if (subtitle != null && !compact) Text(subtitle, style = type.labelMedium, fontSize = 15.5.sp, lineHeight = 22.sp, color = palette.onSurfaceVariant)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
    if (subtitle != null && compact) Text(subtitle, Modifier.padding(start = 2.dp, top = 4.dp), style = type.labelMedium, color = palette.onSurfaceVariant)
}

@Composable
fun AddButton(description: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).shadow(3.dp, CircleShape, ambientColor = Ocean.copy(alpha = .3f), spotColor = Ocean.copy(alpha = .36f))
        .background(blueGlass, CircleShape).border(.8.dp, glassRim, CircleShape).clip(CircleShape).clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        PlusGlyph(Color.White, 20.dp, 2.5.dp)
    }
}

@Composable
fun PlusGlyph(color: Color, side: Dp = 15.dp, width: Dp = 2.4.dp) {
    Canvas(Modifier.size(side)) {
        drawLine(color, Offset(0f, center.y), Offset(size.width, center.y), width.toPx(), StrokeCap.Round)
        drawLine(color, Offset(center.x, 0f), Offset(center.x, size.height), width.toPx(), StrokeCap.Round)
    }
}

@Composable
fun TickGlyph(color: Color, side: Dp = 20.dp, width: Dp = 3.dp) {
    Canvas(Modifier.size(side)) {
        val w = size.width
        val middle = Offset(w * .38f, w * .79f)
        drawLine(color, Offset(w * .08f, w * .5f), middle, width.toPx(), StrokeCap.Round)
        drawLine(color, middle, Offset(w * .92f, w * .21f), width.toPx(), StrokeCap.Round)
    }
}

@Composable
fun DayControls(day: Int, switchTheme: () -> Unit, open: () -> Unit) {
    val night = isNight
    Row(Modifier.shadow(4.dp, CircleShape, ambientColor = softShadow, spotColor = softShadow)
        .clip(CircleShape).background(palette.surface).border(.7.dp, palette.outlineVariant.copy(alpha = .5f), CircleShape),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = switchTheme), contentAlignment = Alignment.Center) {
            Icon(if (night) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                if (night) "Switch to light mode" else "Switch to dark mode", Modifier.size(22.dp),
                tint = if (night) Color(0xFFFFD378) else palette.onSurface)
        }
        VerticalDivider(Modifier.height(20.dp), color = palette.outlineVariant, thickness = .7.dp)
        CalendarButton(day, open)
    }
}

@Composable
private fun CalendarButton(day: Int, open: () -> Unit) {
    val ink = palette.onSurface
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = open)
        .semantics { contentDescription = "Open calendar" }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(24.dp)) {
            val u = size.width / 24f
            drawRoundRect(ink, Offset(2.5f*u, 4.2f*u), Size(19*u, 17.7f*u), CornerRadius(4*u, 4*u), style = Stroke(1.8f*u))
            drawLine(ink, Offset(3*u, 9*u), Offset(21*u, 9*u), 1.7f*u)
            listOf(7.5f, 16.5f).forEach { drawLine(ink, Offset(it*u, 2*u), Offset(it*u, 6*u), 1.9f*u, StrokeCap.Round) }
        }
        Text(day.toString(), Modifier.offset(y = 3.dp), color = ink, style = type.labelSmall, fontSize = with(LocalDensity.current) { 8.8.dp.toSp() },
            lineHeight = with(LocalDensity.current) { 10.dp.toSp() }, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun SectionTitle(title: String, modifier: Modifier = Modifier, action: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).padding(start = 2.dp).semantics { heading() }, style = type.headlineSmall, color = palette.onBackground)
        action()
    }
}

@Composable
fun FieldTitle(text: String) {
    Text(text, Modifier.padding(start = 5.dp, top = 19.dp, bottom = 9.dp).semantics { heading() }, color = palette.onSurfaceVariant, style = type.labelMedium)
}

@Composable
fun Footnote(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(horizontal = 5.dp, vertical = 9.dp), color = palette.onSurfaceVariant, style = type.bodySmall)
}

@Composable
fun InnerLine(start: Dp = 16.dp) {
    HorizontalDivider(Modifier.padding(start = start), thickness = .65.dp, color = palette.outlineVariant)
}

@Composable
fun PageBar(title: String, back: () -> Unit, action: String? = null, enabled: Boolean = true, cancel: Boolean = false, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.widthIn(min = 78.dp), contentAlignment = Alignment.CenterStart) {
            TextButton(onClick = back, contentPadding = PaddingValues(horizontal = 6.dp)) {
                if (!cancel) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, null, Modifier.size(26.dp))
                Text(if (cancel) "Cancel" else "Back", style = type.bodyLarge)
            }
        }
        Text(title, Modifier.weight(1f).semantics { heading() }, textAlign = TextAlign.Center, style = type.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Box(Modifier.widthIn(min = 78.dp), contentAlignment = Alignment.CenterEnd) {
            if (action != null) TextButton(onClick = onAction, enabled = enabled) { Text(action, style = type.labelLarge) }
        }
    }
}

@Composable
fun BlueButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) {
    Button(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth().heightIn(min = 52.dp), colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = palette.onPrimary)) {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(7.dp)) }
        Text(text, style = type.labelLarge)
    }
}

@Composable
fun Segments(labels: List<String>, index: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(palette.surfaceContainer).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        labels.forEachIndexed { i, label ->
            val selected = index == i
            val bg by animateColorAsState(if (selected) palette.surface else Color.Transparent, label = "Segment")
            Box(Modifier.weight(1f).heightIn(min = 36.dp).clip(RoundedCornerShape(9.dp)).background(bg)
                .semantics { this.selected = selected }.clickable(role = Role.RadioButton) { onChange(i) }.padding(vertical = 7.dp, horizontal = 2.dp), contentAlignment = Alignment.Center) {
                Text(label, style = type.labelMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) palette.onSurface else palette.onSurfaceVariant, textAlign = TextAlign.Center, fontSize = 13.5.sp)
            }
        }
    }
}

@Composable
fun ToggleRow(label: String, checked: Boolean, icon: ImageVector? = null, tint: Color = Ocean,
              subtitle: String? = null, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Box(Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = change)) {
        SettingRow(label, icon, tint, subtitle, trailing = { Switch(checked, onCheckedChange = null, enabled = enabled) })
    }
}

@Composable
fun SettingRow(label: String, icon: ImageVector? = null, tint: Color = Ocean, subtitle: String? = null,
               value: String? = null, destructive: Boolean = false, onClick: (() -> Unit)? = null,
               trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick))
        .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Box(Modifier.size(32.dp).background(tint, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(21.dp), tint = Color.White)
            }
            Spacer(Modifier.width(12.dp))
        }
        val stacked = LocalDensity.current.fontScale > 1.2f || (value?.length ?: 0) > 15
        Column(Modifier.weight(1f)) {
            Text(label, style = type.bodyLarge, fontWeight = FontWeight.Medium, color = if (destructive) palette.error else palette.onSurface)
            if (subtitle != null) Text(subtitle, style = type.bodySmall, color = palette.onSurfaceVariant)
            if (stacked && value != null) Text(value, style = type.bodyMedium, color = palette.onSurfaceVariant)
        }
        if (!stacked && value != null) Text(value, Modifier.padding(start = 8.dp), style = type.bodyMedium, color = palette.onSurfaceVariant)
        if (trailing != null) trailing()
        else if (onClick != null && !destructive) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(21.dp), tint = palette.outline)
    }
}

@Composable
fun EmptyPanel(icon: Int, title: String, detail: String, action: String? = null, onAction: () -> Unit = {}) {
    Panel {
        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(artwork[icon].image), null, Modifier.size(66.dp))
            Spacer(Modifier.height(16.dp))
            Text(title, textAlign = TextAlign.Center, style = type.titleLarge)
            Text(detail, Modifier.padding(top = 6.dp), textAlign = TextAlign.Center, style = type.bodyMedium, color = palette.onSurfaceVariant)
            if (action != null) BlueButton(action, onAction, Modifier.padding(top = 20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionSheet(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = palette.background) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f).semantics { heading() }, style = type.headlineSmall)
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = close).padding(7.dp).background(palette.surfaceContainer, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, "Close", Modifier.size(20.dp), tint = palette.onSurfaceVariant)
                }
            }
            content()
        }
    }
}

@Composable
fun ChoicePanel(choices: List<String>, selected: String, pick: (String) -> Unit) {
    Panel {
        choices.forEachIndexed { i, option ->
            if (i != 0) InnerLine()
            SettingRow(option, onClick = { pick(option) }, trailing = {
                if (option == selected) Icon(Icons.Rounded.Check, "Selected", tint = palette.primary)
            })
        }
    }
}

@Composable
fun Confirm(title: String, body: String, action: String, close: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = close, containerColor = palette.surface, shape = RoundedCornerShape(24.dp),
        title = { Text(title, style = type.titleLarge) }, text = { Text(body, style = type.bodyMedium) },
        confirmButton = { TextButton(onClick = { close(); confirm() }) { Text(action, color = palette.error) } },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } })
}

@Composable
fun StarterDialog(close: () -> Unit, clean: (Boolean) -> Unit) {
    Dialog(onDismissRequest = close) {
        Panel {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp)) {
                Text("Starter data", style = type.titleLarge)
                Text("These examples let you explore Daymark. Clear their sample history and choose whether to keep untouched starter habits. Your own check-ins and edited habits will stay.",
                    Modifier.padding(vertical = 14.dp), style = type.bodyMedium, color = palette.onSurfaceVariant)
                BlueButton("Keep habits, clear samples", { clean(true); close() })
                TextButton(onClick = { clean(false); close() }, modifier = Modifier.fillMaxWidth()) { Text("Remove starter data", color = palette.error) }
                TextButton(onClick = close, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
            }
        }
    }
}

data class Tab(val route: String, val title: String)
val tabs = listOf(Tab("today", "Today"), Tab("insights", "Insights"), Tab("reminders", "Reminders"), Tab("settings", "Settings"))

@Composable
fun TabBar(route: String, onSelect: (String) -> Unit) {
    val rim = if (isNight) Color(0x25FFFFFF) else Color(0x0F26466B)
    val cell = (minOf(windowWidth, 646.dp) - 36.dp) / tabs.size
    val labelSize = with(LocalDensity.current) { minOf(11.sp.toDp(), ((cell - 12.dp) / 5.4f).coerceAtLeast(10.dp)).toSp() }
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 13.dp, vertical = 6.dp)) {
        Row(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 620.dp).fillMaxWidth()
            .shadow(9.dp, CircleShape, ambientColor = softShadow, spotColor = softShadow).clip(CircleShape)
            .background(palette.surface).border(.8.dp, rim, CircleShape).padding(5.dp)) {
            tabs.forEachIndexed { i, tab ->
                val selected = route == tab.route
                val tint by animateColorAsState(if (selected) palette.primary else palette.onSurfaceVariant, label = "Tab")
                val selectedTint by animateColorAsState(if (selected) palette.primary.copy(alpha = if (isNight) .18f else .1f) else Color.Transparent, label = "Tab fill")
                Column(Modifier.weight(1f).clip(CircleShape).background(selectedTint).semantics { this.selected = selected }.clickable(role = Role.Tab) { onSelect(tab.route) }
                    .heightIn(min = 54.dp).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
                        when (i) {
                            0 -> Box(Modifier.size(22.dp).then(if (selected) Modifier.background(tint, RoundedCornerShape(6.dp))
                                else Modifier.border(2.dp, tint, RoundedCornerShape(6.dp))), contentAlignment = Alignment.Center) {
                                TickGlyph(if (selected) Color.White else tint, 14.dp, 2.35.dp)
                            }
                            1 -> Row(Modifier.height(22.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                                listOf(14, 22, 10).forEach { Box(Modifier.width(5.dp).height(it.dp).background(tint, CircleShape)) }
                            }
                            2 -> Icon(if (selected) Icons.Rounded.Notifications else Icons.Outlined.NotificationsNone, null, Modifier.size(28.dp), tint)
                            else -> Icon(if (selected) Icons.Rounded.Settings else Icons.Outlined.Settings, null, Modifier.size(26.dp), tint)
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(tab.title, style = type.labelSmall, fontSize = labelSize, lineHeight = labelSize * 1.36f,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
