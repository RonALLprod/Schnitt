package app.absentmotion.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.absentmotion.R
import app.absentmotion.library.Achievement
import app.absentmotion.library.Achievements
import app.absentmotion.ui.theme.Am
import java.util.Calendar
import kotlinx.coroutines.delay

/**
 * Adds editing time to the achievements while the editor is open. Called once
 * from the editor; it writes every thirty seconds.
 */
@Composable
internal fun AchievementClock() {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        var last = System.currentTimeMillis()
        while (true) {
            delay(30_000)
            val now = System.currentTimeMillis()
            val seconds = ((now - last) / 1000).coerceIn(0, 120)
            last = now
            Achievements.add(context, Achievement.Counter.EditingSeconds, seconds)
            if (Calendar.getInstance().get(Calendar.HOUR_OF_DAY) in 0..4) Achievements.add(context, Achievement.Counter.NightSeconds, seconds)
        }
    }
}

@Composable
private fun achievementLabel(achievement: Achievement, shown: Boolean): String = when {
    !shown -> stringResource(R.string.achievement_secret)
    achievement.title != null -> stringResource(achievement.title)
    achievement.counter == Achievement.Counter.EditingSeconds -> "${achievement.goal / 3600} h"
    achievement.counter == Achievement.Counter.Stems -> stringResource(R.string.split_audio)
    else -> achievement.id
}

/** One achievement tile: label, progress bar and percentage, matching the home cards. */
@Composable
private fun AchievementTile(achievement: Achievement, value: Long, done: Boolean, shown: Boolean, modifier: Modifier = Modifier) {
    val fraction = if (shown) Achievements.fraction(value, achievement.goal) else 0f
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier.fillMaxWidth()
            .clip(shape)
            .background(if (done) Am.Accent.copy(alpha = 0.08f) else Am.HomePanel)
            .border(if (done) 1.dp else 0.5.dp, if (done) Am.Accent else Am.HomeLine, shape)
            .padding(horizontal = 11.dp, vertical = 10.dp)
    ) {
        Text(
            achievementLabel(achievement, shown),
            color = if (done) Am.Accent else Am.HomeInk,
            fontSize = 13.sp,
            fontWeight = if (done) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(9.dp))
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
            color = Am.Accent,
            trackColor = Am.HomeLine.copy(alpha = 0.6f),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (!shown) "?" else "${(fraction * 100).toInt()}%",
            color = if (done) Am.Accent else Am.HomeMid,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
internal fun AchievementsScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val total = Achievement.entries.size
    AlertDialog(
        onDismissRequest = onClose,
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.achievements), Modifier.weight(1f), color = Am.HomeInk)
                Text(
                    "${Achievements.unlockedCount(context)} / $total",
                    color = Am.HomeMid, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                )
            }
        },
        text = {
            key(Achievements.revision) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Achievement.entries.chunked(2).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            row.forEach { achievement ->
                                val value = Achievements.progress(context, achievement.counter)
                                val done = value >= achievement.goal
                                AchievementTile(
                                    achievement, value, done,
                                    shown = Achievements.visible(achievement, done),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(9.dp))
                    }
                }
            }
        },
        confirmButton = { DialogPill(stringResource(R.string.action_close), primary = true, onClick = onClose) },
        containerColor = Am.Card,
    )
}
