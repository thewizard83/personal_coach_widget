package it.personalcoach.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.text.TextPaint
import android.util.TypedValue
import androidx.core.content.res.ResourcesCompat
import android.view.View
import android.widget.RemoteViews
import org.json.JSONObject

/** Widget della schermata home: avanzamento del piano e prossima seduta. */
class CoachWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) manager.updateAppWidget(id, costruisci(context))
    }

    companion object {
        const val PREFS = "personal_coach_widget"
        const val CHIAVE = "dati"

        fun aggiornaTutti(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, CoachWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val views = costruisci(context)
            for (id in ids) manager.updateAppWidget(id, views)
        }

        /** Fascia del pettorale: il colore dice che seduta è (come nell'app). */
        private fun fasciaTipo(tipo: String): Int = when (tipo) {
            "piscina" -> R.drawable.coach_fascia_piscina
            "qualita" -> R.drawable.coach_fascia_qualita
            "test" -> R.drawable.coach_fascia_test
            "gara" -> R.drawable.coach_fascia_gara
            "scarico" -> R.drawable.coach_fascia_scarico
            else -> R.drawable.coach_fascia_corsa
        }

        /**
         * I widget non caricano i font @font: il testo in Barlow Condensed è
         * disegnato bianco su una bitmap e tinto dal layout (android:tint),
         * così segue il tema chiaro/scuro. [stretto] = solo cifre, ritaglio
         * aderente (dal colmo delle cifre alla linea di base).
         */
        private fun testo(context: Context, s: String, font: Int, sp: Float, stretto: Boolean = false): Bitmap {
            val r = context.resources
            val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, r.displayMetrics)
                typeface = try { ResourcesCompat.getFont(context, font) } catch (_: Exception) { null }
                fontFeatureSettings = "tnum"
            }
            val t = s.ifEmpty { " " }
            val w = kotlin.math.ceil(p.measureText(t)).toInt().coerceAtLeast(1)
            val (alto, basso) = if (stretto) {
                val b = Rect(); p.getTextBounds(t, 0, t.length, b); Pair(b.top.toFloat(), 0f)
            } else Pair(p.fontMetrics.ascent, p.fontMetrics.descent)
            val h = kotlin.math.ceil(basso - alto).toInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.density = r.displayMetrics.densityDpi
            Canvas(bmp).drawText(t, 0f, -alto, p)
            return bmp
        }

        private fun scrivi(v: RemoteViews, context: Context, id: Int, s: String, font: Int, sp: Float, stretto: Boolean = false) =
            v.setImageViewBitmap(id, testo(context, s, font, sp, stretto))

        fun costruisci(context: Context): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.coach_widget)
            val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CHIAVE, null)

            // Tocco sul widget → apre l'app
            context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { intent ->
                val pi = PendingIntent.getActivity(
                    context, 0, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                v.setOnClickPendingIntent(R.id.coach_radice, pi)
            }
            if (raw == null) {
                scrivi(v, context, R.id.coach_etichetta, "PersonalCoach", R.font.barlow_condensed_bold, 17f)
                scrivi(v, context, R.id.coach_numero, "10", R.font.barlow_condensed_extrabold, 64f, true)
                scrivi(v, context, R.id.coach_unita, "km", R.font.barlow_condensed_bold, 20f)
                return v
            }

            try {
                val d = JSONObject(raw)
                val settimana = d.optInt("settimana", 1)
                val totale = d.optInt("totale", 22)
                val streak = d.optInt("streak", 0)
                val percentuale = d.optInt("percentuale", 0)
                v.setProgressBar(R.id.coach_barra, 100, percentuale.coerceIn(2, 100), false)
                val piede = "Sett. $settimana/$totale" + if (streak > 0) " · $streak di fila" else ""
                scrivi(v, context, R.id.coach_settimana, piede, R.font.barlow_condensed_bold, 15f)

                val p = d.optJSONObject("prossima")
                if (p == null) {
                    v.setInt(R.id.coach_fascia, "setBackgroundResource", R.drawable.coach_fascia_scarico)
                    scrivi(v, context, R.id.coach_etichetta, "Piano completato", R.font.barlow_condensed_bold, 17f)
                    scrivi(v, context, R.id.coach_ora, "", R.font.barlow_condensed_bold, 17f)
                    scrivi(v, context, R.id.coach_numero, "${d.optInt("fatte", 0)}", R.font.barlow_condensed_extrabold, 64f, true)
                    scrivi(v, context, R.id.coach_unita, "fatte", R.font.barlow_condensed_bold, 20f)
                    v.setTextViewText(R.id.coach_titolo, "Hai finito tutte le sedute")
                    v.setTextViewText(R.id.coach_quando, "Obiettivo: 10 km in un'ora")
                    v.setViewVisibility(R.id.coach_nota, View.GONE)
                } else {
                    val tipo = p.optString("tipo", "corsa")
                    v.setInt(R.id.coach_fascia, "setBackgroundResource", fasciaTipo(tipo))

                    // "Lun 30 nov · 18:30" → giorno e ora (i campi separati, se ci sono, vincono)
                    val quando = p.optString("quando", "").split(" · ")
                    val giorno = if (p.optBoolean("oggi", false)) "Oggi"
                        else p.optString("giorno", "").ifEmpty { quando.firstOrNull() ?: "" }
                    val ora = p.optString("ora", "").ifEmpty { if (quando.size > 1) quando[1] else "" }
                    val nomeTipo = p.optString("nomeTipo", "Corsa")
                    scrivi(v, context, R.id.coach_etichetta, if (giorno.isEmpty()) nomeTipo else "$nomeTipo · $giorno", R.font.barlow_condensed_bold, 17f)
                    scrivi(v, context, R.id.coach_ora, ora, R.font.barlow_condensed_bold, 17f)

                    val minuti = p.optInt("minuti", 0)
                    if (minuti > 0) {
                        scrivi(v, context, R.id.coach_numero, "$minuti", R.font.barlow_condensed_extrabold, 64f, true)
                        scrivi(v, context, R.id.coach_unita, "min", R.font.barlow_condensed_bold, 20f)
                    } else {
                        scrivi(v, context, R.id.coach_numero, "$settimana", R.font.barlow_condensed_extrabold, 64f, true)
                        scrivi(v, context, R.id.coach_unita, "sett.", R.font.barlow_condensed_bold, 20f)
                    }
                    v.setTextViewText(R.id.coach_titolo, p.optString("titolo", ""))

                    // Luogo e blocchi centrali; i minuti totali sono già il numero grande
                    val riassunto = p.optString("riassunto", "")
                        .replace(Regex("""\s*·\s*[\d'"]+\s*totali$"""), "")
                    val dettagli = listOf(p.optString("luogo", ""), riassunto).filter { it.isNotBlank() }
                    v.setTextViewText(R.id.coach_quando, dettagli.joinToString(" · "))

                    val nota = p.optString("nota", "")
                    if (nota.isNotEmpty()) {
                        v.setTextViewText(R.id.coach_nota, nota)
                        v.setViewVisibility(R.id.coach_nota, View.VISIBLE)
                    } else {
                        v.setViewVisibility(R.id.coach_nota, View.GONE)
                    }
                }
            } catch (_: Exception) {
                // dati non validi: resta il layout di default
            }
            return v
        }
    }
}
