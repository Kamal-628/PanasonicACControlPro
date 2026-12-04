package com.panasonicac.controlpro.widget

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.*
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.*
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.datastore.preferences.core.Preferences
import com.panasonicac.controlpro.data.settings.acPrefs
import com.panasonicac.controlpro.data.settings.toCached
import com.panasonicac.controlpro.work.CommandWorker
import kotlinx.coroutines.flow.first

/** Shows the LAST KNOWN state (cached), with a power toggle that goes through the normal command path. */
class AcWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val c = context.acPrefs.data.first().toCached()
        provideContent {
            val bg = ColorProvider(Color(0xFF121B26)); val fg = ColorProvider(Color(0xFFE6EEF7))
            val accent = ColorProvider(if (c?.power == true) Color(0xFF5CD6F5) else Color(0xFF9FB1C4))
            Column(
                GlanceModifier.fillMaxSize().background(bg).padding(14.dp)
                    .clickable(actionRunCallback<ToggleCallback>()),
                verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(if (c == null) "--°" else "${c.target.toInt()}°", style = TextStyle(color = accent, fontSize = 34.sp, fontWeight = FontWeight.Bold))
                Text(if (c?.power == true) "ON · tap to turn off" else "OFF · tap to turn on", style = TextStyle(color = fg, fontSize = 12.sp))
                if (c?.room != null) Text("Room ${"%.1f".format(c.room)}°", style = TextStyle(color = fg, fontSize = 11.sp))
                if (c?.demo == true) Text("DEMO", style = TextStyle(color = accent, fontSize = 10.sp))
            }
        }
    }
}

class ToggleCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        CommandWorker.enqueue(context, "toggle", "Widget")
    }
}

class AcWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AcWidget()
}
