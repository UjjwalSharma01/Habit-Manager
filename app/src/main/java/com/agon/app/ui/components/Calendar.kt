package com.agon.app.ui.components

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agon.app.data.*
import com.agon.app.ui.theme.Ocean

@Composable
fun WeekStrip(day: Long, monday: Boolean, onSelect: (Long) -> Unit) {
    val start = day.weekFirst(monday)
    val short = compactText
    val currentDay by rememberUpdatedState(day)
    AnimatedContent(targetState = start, label = "Week", transitionSpec = {
        val sign = if (targetState > initialState) 1 else -1
        (slideInHorizontally { it * sign } + fadeIn()) togetherWith (slideOutHorizontally { -it * sign } + fadeOut())
    }) { week ->
        Row(Modifier.fillMaxWidth().pointerInput(week) {
            var dx = 0f
            detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = {
                if (dx < -42.dp.toPx()) onSelect(currentDay + 7)
                if (dx > 42.dp.toPx()) onSelect(currentDay - 7)
            }) { change, amount -> change.consume(); dx += amount }
        }) {
            repeat(7) { index ->
                val d = week + index
                val chosen = day == d
                val shape = RoundedCornerShape(20.dp)
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Column(Modifier.widthIn(max = 44.dp).fillMaxWidth().heightIn(min = 62.dp)
                        .then(if (chosen) Modifier.shadow(5.dp, shape, ambientColor = Ocean.copy(alpha = .3f), spotColor = Ocean.copy(alpha = .35f)).background(blueGlass, shape) else Modifier)
                        .clip(shape).clickable(role = Role.Button) { onSelect(d) }.semantics { selected = chosen; contentDescription = d.dateText("EEEE, MMMM d, yyyy") }
                        .padding(vertical = 8.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(d.dateText("EEE").take(if (short) 2 else 3), style = type.labelMedium, fontSize = 13.sp, lineHeight = 17.sp,
                            color = if (chosen) Color.White else palette.onSurfaceVariant, maxLines = 1)
                        Spacer(Modifier.height(3.dp))
                        Text(d.date.dayOfMonth.toString(), style = type.titleMedium, maxLines = 1,
                            fontSize = with(LocalDensity.current) { minOf(18.sp.toDp(), 26.dp).toSp() },
                            color = if (chosen) Color.White else palette.onBackground)
                    }
                }
            }
        }
    }
}

@Composable
fun MonthGrid(selected: Long, today: Long, monday: Boolean, habit: Habit? = null, restEdits: Map<Long, Boolean>? = null, onSelect: (Long) -> Unit) {
    val planning = restEdits != null
    val firstOfMonth = selected.date.withDayOfMonth(1).toEpochDay()
    var month by rememberSaveable(firstOfMonth) { mutableLongStateOf(firstOfMonth) }
    val from = month.weekFirst(monday)
    val last = month + month.date.lengthOfMonth() - 1
    val color = if (habit != null) artwork[habit.icon].accent else Ocean
    Column(Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(month.dateText("MMMM yyyy"), Modifier.weight(1f).padding(start = 8.dp), style = type.titleMedium)
            IconButton(onClick = { month = month.date.minusMonths(1).toEpochDay() }, enabled = habit == null || month > habit.since) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous month")
            }
            IconButton(onClick = { month = month.date.plusMonths(1).toEpochDay() }, enabled = habit == null || last < today || planning && last < 100000L) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next month")
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
            repeat(7) { i -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text((from+i).dateText("EEE").take(if (compactText) 2 else 3), style = type.labelSmall, maxLines = 1, color = palette.onSurfaceVariant)
            } }
        }
        repeat(((last - from) / 7 + 1).toInt()) { row ->
            Row(Modifier.fillMaxWidth()) {
                repeat(7) { col ->
                    val day = from + row * 7 + col
                    Box(Modifier.weight(1f).height(42.dp), contentAlignment = Alignment.Center) {
                        if (day in month..last) {
                            val rest = restEdits?.get(day) ?: (habit?.isRest(day) == true)
                            val active = when {
                                habit == null -> true
                                planning -> day <= 100000L && (habit.isRest(day) || habit.canPlanRest(day))
                                else -> day in habit.since..today && (rest || habit.canCheckIn(day, monday))
                            }
                            val picked = !planning && day == selected
                            val logged = habit?.logged(day) == true
                            val done = logged || habit?.done(day) == true
                            val partly = habit != null && habit.value(day) > 0 && !done
                            val bg = when { rest -> Ocean; picked -> color; !planning && done -> color.copy(alpha = .19f); else -> Color.Transparent }
                            val ink = when { rest || picked -> Color.White; !active -> palette.outline.copy(alpha = .6f); day == today -> palette.primary; else -> palette.onSurface }
                            Box(Modifier.size(37.dp).clip(CircleShape).background(bg).clickable(enabled = active, role = Role.Button) { onSelect(day) }
                                .semantics {
                                    this.selected = if (planning) rest else picked
                                    if (partly && !rest) stateDescription = habit?.status(day).orEmpty()
                                    contentDescription = day.dateText("MMMM d") + when { rest -> ", planned rest"; logged -> ", logged"; done -> ", completed"; !active && day <= today -> ", not scheduled"; else -> "" }
                                }, contentAlignment = Alignment.Center) {
                                Text(day.date.dayOfMonth.toString(), Modifier.offset(y = if (rest) (-3).dp else 0.dp), style = type.labelMedium, fontWeight = if (day == today || done || picked) FontWeight.Bold else FontWeight.Medium, color = ink)
                                if (rest) Icon(Icons.Rounded.Bedtime, null, Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp).size(9.dp), tint = Color.White)
                                else if (partly) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp).size(4.dp).background(if (picked) Color.White else color, CircleShape))
                            }
                        }
                    }
                }
            }
        }
    }
}
