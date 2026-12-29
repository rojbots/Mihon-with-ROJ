// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tachiyomi.domain.library.model.LibraryManga

@Composable
fun rojText(ar: String, en: String, fr: String, es: String): String {
    return when (androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language) {
        "ar" -> ar
        "fr" -> fr
        "es" -> es
        else -> ar.split('|').zip(en.split('|')).joinToString("|") { (key, fallback) ->
            RojUi.translate(key, fallback)
        }
    }
}

data class RojStats(val titles:Int=0,val done:Long=0,val total:Long=0,val empty:Int=0) {
    val label: String get() {
        if(total==0L) return "—"
        val p=java.math.BigDecimal.valueOf(done).movePointRight(2)
            .divide(java.math.BigDecimal.valueOf(total),3,java.math.RoundingMode.HALF_UP)
        if(done<total && p.toInt()==100) return "<100%"
        if(done>0 && p.signum()==0) return "<0.001%"
        return p.stripTrailingZeros().toPlainString()+"%"
    }
    companion object {
        fun from(rows:List<LibraryManga>):RojStats {
            val works=rows.distinctBy { it.id }
            return RojStats(works.size,works.sumOf { it.readCount.coerceIn(0L,it.totalChapters.coerceAtLeast(0L)) },
                works.sumOf { it.totalChapters.coerceAtLeast(0L) },works.count { it.totalChapters<=0 })
        }
    }
}

@Composable
fun RojProgressChip(stats:RojStats) {
    var open by remember { mutableStateOf(false) }
    Surface(onClick={ open=true },shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.secondaryContainer,
        modifier=Modifier.padding(horizontal=1.dp)) {
        val density=androidx.compose.ui.platform.LocalDensity.current
        val label=if(density.fontScale>1.2f) stats.label.toString().substringBefore(".").let{if("." in stats.label) it+"%" else it} else stats.label
        Text(label,fontSize=(11f/density.fontScale.coerceAtLeast(1f)).sp,maxLines=1,modifier=Modifier.padding(horizontal=4.dp,vertical=3.dp))
    }
    if(open) AlertDialog(onDismissRequest={open=false},title={ Text(rojText("تقدّم المكتبة","Library progress","Progression globale","Progreso de la biblioteca")) },
        text={ Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(stats.label,style=MaterialTheme.typography.headlineMedium)
            LinearProgressIndicator(progress={ stats.done.toFloat()/stats.total.coerceAtLeast(1) },modifier=Modifier.fillMaxWidth())
            Text(rojText("الفصول المقروءة","Chapters read","Chapitres lus","Capítulos leídos")+"  "+stats.done+" / "+stats.total)
            Text(rojText("المتبقي","Remaining","Restants","Restantes")+"  "+(stats.total-stats.done))
            Text(rojText("الأعمال","Titles","Titres","Títulos")+"  "+stats.titles)
            if(stats.empty>0) Text(rojText("بلا فصول معروفة","Without known chapters","Sans chapitres connus","Sin capítulos conocidos")+"  "+stats.empty)
            Text(rojText("يشمل كل فئات المكتبة. يُحسب كل عمل مرة واحدة، وفق الفصول المسجّلة كمقروءة.",
                "All categories. Each title counts once, using chapters marked read.",
                "Toutes catégories. Chaque titre compte une fois, selon les chapitres marqués lus.",
                "Todas las categorías. Cada título cuenta una vez según los capítulos marcados como leídos."),style=MaterialTheme.typography.bodySmall)
        }},confirmButton={TextButton({open=false}){Text(RojUi.translate("تم"))}})
}

@Composable
fun RojLibraryControls(close:()->Unit,categories:()->Unit,settings:()->Unit) {
    var tab by remember { mutableIntStateOf(-1) }
    if(tab>=0) { RojSmartCategoryStudioDialog(initialTab=tab,onDismiss={tab=-1}); return }
    AlertDialog(onDismissRequest=close,title={Text(rojText("إدارة المكتبة","Library settings","Bibliothèque","Biblioteca"))},
        text={Column(Modifier.verticalScroll(rememberScrollState())) {
            TextButton({close();categories()}) { Text(rojText("الفئات الرئيسية وترتيبها","Manage and reorder categories","Gérer les catégories","Gestionar categorías")) }
            listOf(1, 0, 2, 3, 4).forEach { i ->
                if (i == 2) HorizontalDivider()
                TextButton({ tab = i }) { Text(RojUi.translate(categorySections[i])) }
            }
            TextButton({close();settings()}) { Text(rojText("العرض والفرز والتصفية","Display, sorting and filters","Affichage, tri et filtres","Vista, orden y filtros")) }
        }}, confirmButton={TextButton(close){ Text(RojUi.translate("تم")) }})
}
