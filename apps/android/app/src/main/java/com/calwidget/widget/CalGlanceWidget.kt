package com.calwidget.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.calwidget.data.local.CalDatabase
import com.calwidget.data.local.EventEntity
import com.calwidget.ui.MainActivity
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class CalGlanceWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val dao = CalDatabase.getInstance(context).eventDao()
        val events = dao.getActiveEventsSnapshot(limit = 8)
        val todayLabel = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy.MM.dd (E)"))

        provideContent {
            CalWidgetContent(todayLabel = todayLabel, events = events)
        }
    }
}

@Composable
private fun CalWidgetContent(todayLabel: String, events: List<EventEntity>) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(Color(0xD912161E))
            .padding(12.dp)
            .clickable(actionStartActivity<MainActivity>())
    ) {
        Row(modifier = GlanceModifier.fillMaxWidth()) {
            Text(
                text = todayLabel,
                style = TextStyle(
                    color = ColorProvider(Color(0xFFF3F6FC)),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            )
        }
        Spacer(modifier = GlanceModifier.height(8.dp))

        if (events.isEmpty()) {
            Text(
                text = "등록된 일정/메모가 없습니다. 탭하여 추가하세요.",
                style = TextStyle(
                    color = ColorProvider(Color(0xFFA0AEC0)),
                    fontSize = 12.sp
                )
            )
        } else {
            events.forEach { ev ->
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                ) {
                    Text(
                        text = if (ev.isCompleted) "✓ ${ev.title}" else "• ${ev.title}",
                        style = TextStyle(
                            color = ColorProvider(
                                if (ev.isCompleted) Color(0xFF718096) else Color(0xFFE2E8F0)
                            ),
                            fontSize = 13.sp
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }
}
