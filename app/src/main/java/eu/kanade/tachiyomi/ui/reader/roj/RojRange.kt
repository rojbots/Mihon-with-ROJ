// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.temporal.ChronoUnit

internal fun limits(mode:Int,x:String,y:String,date:Boolean):Pair<String,String>{
    if(mode==5)return "" to ""
    if(mode==4){
        require(date && x.length==4 && x.toInt() in 1000..9999)
        return "$x-01-01" to "$x-12-31"
    }
    fun value(v:String,delta:Int=0)=if(date) LocalDate.parse(v).plusDays(delta.toLong()).toString()
        else Math.addExact(v.toInt(),delta).toString()
    return when(mode){
        0->value(x,1) to ""
        1->"" to value(x,-1)
        2->value(x) to value(x)
        else->{
            val a=if(x.isBlank())"" else value(x)
            val b=if(y.isBlank())"" else value(y)
            require(a.isBlank() || b.isBlank() || (if(date)a<=b else a.toInt()<=b.toInt()))
            a to b
        }
    }
}

internal fun extensionRange(a:String,b:String,date:Boolean,today:LocalDate=LocalDate.now()):List<String>{
    if(date){
        fun age(day:String)=ChronoUnit.DAYS.between(LocalDate.parse(day),today)
        return listOfNotNull(if(a.isBlank())null else "<"+(age(a)+1)+"d",
            if(b.isBlank() || age(b)<=0)null else ">"+(age(b)-1)+"d")
    }
    if(a==b && a.isNotEmpty())return listOf(a)
    return listOfNotNull(if(a.isBlank())null else ">"+(a.toLong()-1),if(b.isBlank())null else "<"+(b.toLong()+1))
}

@Composable fun RangeButton(label:String,low:String="",high:String="",date:Boolean=false,apply:(String,String)->Unit){
    var open by remember {mutableStateOf(false)}
    val c=LocalContext.current
    val summary=when {
        low.isBlank() && high.isBlank()->rojLabel("الكل")
        low==high->low
        high.isBlank()->(rojLabel("من") + " ")+low
        low.isBlank()->(rojLabel("إلى") + " ")+high
        else->low+" – "+high
    }
    OutlinedButton({open=true},Modifier.fillMaxWidth().padding(horizontal=8.dp)){
        Text(label)
        Spacer(Modifier.weight(1f))
        Text(summary,style=MaterialTheme.typography.labelMedium)
    }
    if(!open)return
    var mode by remember{mutableIntStateOf(3)}
    var menu by remember{mutableStateOf(false)}
    var x by remember{mutableStateOf(low)}
    var y by remember{mutableStateOf(high)}
    val names=listOf(if(date)rojLabel("بعد >") else rojLabel("أكبر من >"),if(date)rojLabel("قبل <") else rojLabel("أصغر من <"),rojLabel("يساوي ="),rojLabel("من / إلى"),rojLabel("سنة"),rojLabel("الكل"))
    val range=runCatching { limits(mode,x,y,date) }.getOrNull()
    @Composable fun input(name:String,value:String,onValue:(String)->Unit){
        if(date && mode!=4){
            OutlinedButton({
                val day=runCatching{LocalDate.parse(value)}.getOrDefault(LocalDate.now())
                android.app.DatePickerDialog(c,{_,yr,m,d->onValue(LocalDate.of(yr,m+1,d).toString())},day.year,day.monthValue-1,day.dayOfMonth).show()
            },Modifier.fillMaxWidth()){Text(name+"  "+value.ifBlank{rojLabel("اختيار التاريخ")})}
            if(value.isNotBlank())TextButton({onValue("")}){Text((rojLabel("مسح") + " ")+name)}
        }else OutlinedTextField(value,{s->onValue(s.map{if(it.isDigit())it.digitToInt().digitToChar() else it}.joinToString("").take(11))},
            singleLine=true,label={Text(name)},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
    }
    AlertDialog(onDismissRequest={open=false},title={Text(label)},text={
        Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
            Box {
                FilledTonalButton({menu=true}){Text(names[mode]+"  ▾")}
                DropdownMenu(menu,{menu=false}){
                    names.forEachIndexed{i,t->if(i!=4 || date)DropdownMenuItem(text={Text(t)},onClick={mode=i;menu=false;x="";y=""})}
                }
            }
            if(mode!=5)input(when(mode){3->rojLabel("من");4->rojLabel("السنة");else->rojLabel("القيمة")},x){x=it}
            if(mode==3)input(rojLabel("إلى"),y){y=it}
            if(range==null && x.isNotBlank())Text(rojLabel("تحقق من القيم وترتيبها"),color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={TextButton({range?.let{apply(it.first,it.second)};open=false},enabled=range!=null){Text(rojLabel("تطبيق"))}},
        dismissButton={TextButton({open=false}){Text(rojLabel("إلغاء"))}})
}
