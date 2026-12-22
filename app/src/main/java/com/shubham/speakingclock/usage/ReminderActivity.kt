package com.shubham.speakingclock.usage

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.ui.AppTheme
import com.shubham.speakingclock.util.TimeUtil

/**
 * Acknowledgement screen opened from the break-reminder notification. It deliberately shows no
 * personal data, so it is not behind the PIN lock — acknowledging must be quick.
 */
class ReminderActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val message = UsageMonitor.message(this)
        val defaultNext = Graph.settings(this).value.usageThresholdMin
        setContent {
            AppTheme {
                var next by remember { mutableIntStateOf(defaultNext) }
                Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Time for a break", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text(message, style = MaterialTheme.typography.bodyLarge)
                            Text("Next reminder after", style = MaterialTheme.typography.labelLarge)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(15, 30, 60, 120).distinct().forEach { m ->
                                    FilterChip(selected = next == m, onClick = { next = m },
                                        label = { Text(TimeUtil.durationLabel(m.toLong())) })
                                }
                            }
                            if (next !in listOf(15, 30, 60, 120)) Text("Current: ${TimeUtil.durationLabel(next.toLong())}")
                            Button(onClick = {
                                UsageMonitor.acknowledge(this@ReminderActivity, if (next == defaultNext) 0 else next)
                                finish()
                            }, modifier = Modifier.fillMaxWidth()) { Text("OK, I'll take a break") }
                            Text("Snooze", style = MaterialTheme.typography.labelLarge)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(5, 10, 15).forEach { m ->
                                    OutlinedButton(onClick = {
                                        UsageMonitor.snooze(this@ReminderActivity, m); finish()
                                    }) { Text("$m min") }
                                }
                            }
                            Text("Reminders repeat until you press OK.", color = Color.Gray,
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}
