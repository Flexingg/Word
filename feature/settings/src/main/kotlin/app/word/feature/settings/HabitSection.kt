@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)

package app.word.feature.settings

import androidx.compose.animation.togetherWith
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandVertically
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import app.word.core.designsystem.fluidAppear
import app.word.core.designsystem.FluidSpring
import app.word.core.designsystem.FluidSectionHeader
import app.word.core.designsystem.FluidGroupDivider
import app.word.core.designsystem.FluidGroup
import app.word.core.designsystem.AppearState
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import app.word.core.designsystem.fluid.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import app.word.core.designsystem.fluid.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import app.word.core.designsystem.fluid.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.data.HabitSettings
import app.word.core.data.ReminderTimeMode
import app.word.core.model.habit.GoalType
import app.word.core.model.habit.StreakRule
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val TIME = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)

/** Settings > Daily habit: goal, what counts as a streak day, reminders and the weekly summary. */
@Composable
internal fun HabitSection(viewModel: SettingsViewModel, appear: AppearState) {
    val s by viewModel.habitSettings.collectAsStateWithLifecycle()
    val learned by viewModel.learnedReminder.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(Unit) { viewModel.refreshLearnedReminder() }

    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    FluidSectionHeader("Daily habit", Modifier.fluidAppear(appear, "habit", 0))

    // ----- goal and what counts as a streak day
    FluidGroup(Modifier.fluidAppear(appear, "goal", 1)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Daily goal", style = MaterialTheme.typography.titleMedium)
            Text(
                "Reading and listening both count toward it.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(s.goal.type == GoalType.MINUTES, { viewModel.setGoalType(GoalType.MINUTES) }, label = { Text("Minutes") })
                FilterChip(s.goal.type == GoalType.CHAPTERS, { viewModel.setGoalType(GoalType.CHAPTERS) }, label = { Text("Chapters") })
                FilterChip(s.goal.type == GoalType.PLAN, { viewModel.setGoalType(GoalType.PLAN) }, label = { Text("Today’s plan reading") })
            }
            AnimatedContent(s.goal.type, transitionSpec = { fadeIn(FluidSpring.gentle()) togetherWith fadeOut(FluidSpring.calm()) using SizeTransform() }, label = "goalValue") { type ->
                when (type) {
                    GoalType.MINUTES -> ValueChips(HabitSettings.MINUTE_CHOICES, s.goal.value, "min", viewModel::setGoalValue)
                    GoalType.CHAPTERS -> ValueChips(HabitSettings.CHAPTER_CHOICES, s.goal.value, "ch", viewModel::setGoalValue)
                    GoalType.PLAN -> Text(
                        "The goal is met when you have read or listened to everything your plans ask for today. " +
                            "With no plan, any time in the Word meets it.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        FluidGroupDivider()
        SettingSwitch(
            "Streak counts any time in the Word",
            if (s.streakRule == StreakRule.ANY_ACTIVITY) "A day counts when you read or listen for a minute or finish a chapter. Gentle."
            else "A day counts only when you reach your daily goal.",
            s.streakRule == StreakRule.ANY_ACTIVITY,
        ) { viewModel.setStreakRule(if (it) StreakRule.ANY_ACTIVITY else StreakRule.GOAL_MET) }
    }

    // ----- reminders and the weekly note
    var picking by remember { mutableStateOf(false) }
    FluidGroup(Modifier.fluidAppear(appear, "reminders", 2)) {
        SettingSwitch("Daily reminder", "A gentle nudge, only when you have not been in the Word yet today", s.remindersEnabled) {
            viewModel.setRemindersEnabled(it)
            if (it) ensureNotificationPermission()
        }
        AnimatedVisibility(
            visible = s.remindersEnabled,
            enter = fadeIn(FluidSpring.gentle()) + expandVertically(FluidSpring.morph()),
            exit = fadeOut(FluidSpring.calm()) + shrinkVertically(FluidSpring.morph()),
        ) {
            Column {
                FluidGroupDivider()
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Reminder time", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(s.reminderMode == ReminderTimeMode.AUTO, { viewModel.setReminderMode(ReminderTimeMode.AUTO) }, label = { Text("Learn from my habits") })
                        FilterChip(s.reminderMode == ReminderTimeMode.FIXED, { viewModel.setReminderMode(ReminderTimeMode.FIXED) }, label = { Text("Fixed time") })
                    }
                    if (s.reminderMode == ReminderTimeMode.AUTO) {
                        Text(
                            if (learned.learned) "Around ${learned.time.format(TIME)}, when you usually start (last 14 days)."
                            else "${learned.time.format(TIME)} for now. It adjusts once there are a few days of history.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { picking = true }) { Text(s.fixedReminder.format(TIME)) }
                        }
                    }
                }
            }
        }
        FluidGroupDivider()
        SettingSwitch("Weekly summary", "A short note on Sunday evening about your week in the Word", s.weeklySummary) {
            viewModel.setWeeklySummary(it)
            if (it) ensureNotificationPermission()
        }
    }
    if (picking) {
        val state = rememberTimePickerState(s.fixedReminder.hour, s.fixedReminder.minute, is24Hour = false)
        AlertDialog(
            onDismissRequest = { picking = false },
            title = { Text("Reminder time") },
            text = { TimePicker(state) },
            confirmButton = {
                TextButton(onClick = { viewModel.setFixedReminder(LocalTime.of(state.hour, state.minute)); picking = false }) { Text("Set") }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ValueChips(choices: List<Int>, selected: Int, unit: String, onPick: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { v ->
            FilterChip(selected == v, { onPick(v) }, label = { Text("$v $unit") })
        }
        if (selected !in choices) FilterChip(true, { }, label = { Text("$selected $unit") })
    }
}
