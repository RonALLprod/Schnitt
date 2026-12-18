package app.absentmotion.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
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

@Composable
internal fun AchievementsScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val total = Achievement.entries.size
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.achievements), color = Am.Navy) },
        text = {
            key(Achievements.revision) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "${Achievements.unlockedCount(context)} / $total", Modifier.padding(bottom = 10.dp),
                        color = Am.HomeMid, fontSize = 13.sp,
                    )
                    Achievement.entries.forEach { achievement ->
                        val value = Achievements.progress(context, achievement.counter)
                        val done = value >= achievement.goal
                        val shown = Achievements.visible(achievement, done)
                        val fraction = if (shown) Achievements.fraction(value, achievement.goal) else 0f
                        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    achievementLabel(achievement, shown),
                                    color = if (done) Am.Accent else Am.Navy, fontSize = 14.sp, fontWeight = if (done) FontWeight.Bold else FontWeight.Normal,
                                )
                                Spacer(Modifier.height(5.dp))
                                LinearProgressIndicator(
                                    progress = { fraction },
                                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                                    color = Am.Accent, trackColor = Am.Navy.copy(alpha = 0.1f),
                                )
                            }
                            Text(
                                if (!shown) "?" else "${(fraction * 100).toInt()}%",
                                Modifier.padding(start = 10.dp), color = Am.HomeMid, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { DialogPill(stringResource(R.string.action_close), primary = true, onClick = onClose) },
        containerColor = Am.Card,
    )
}
