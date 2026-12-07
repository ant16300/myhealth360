from pathlib import Path
root=Path(__file__).resolve().parents[2]/'Health360'
p=root/'app/src/main/java/ru/health360/app/MainActivity.kt'
s=p.read_text()
s=s.replace('import androidx.compose.ui.graphics.Color\n','import androidx.compose.ui.graphics.Color\nimport androidx.compose.ui.graphics.Brush\nimport androidx.compose.ui.draw.clip\n')
s=s.replace('private val Bg = Color(0xFF0D1318)\nprivate val Panel = Color(0xFF18232B)\nprivate val Mint = Color(0xFF78DCCB)\nprivate val Muted = Color(0xFF9BAEB8)','private val Bg = Color(0xFF091316)\nprivate val Panel = Color(0xFF142327)\nprivate val PanelRaised = Color(0xFF1B3034)\nprivate val Mint = Color(0xFF76E4CF)\nprivate val Sky = Color(0xFF8CBFFF)\nprivate val Muted = Color(0xFFA0B6B8)')
s=s.replace('darkColorScheme(primary = Mint, secondary = Mint, background = Bg, surface = Panel, onBackground = Color.White, onSurface = Color.White)','darkColorScheme(primary = Mint, secondary = Sky, background = Bg, surface = Panel, surfaceVariant = PanelRaised, onBackground = Color.White, onSurface = Color.White)')
old='''            Text("МОЁ ЗДОРОВЬЕ 360", color = Mint, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
            when (tab) {
                0 -> HomeScreen(measurements.size, medicines.count { it.active }, reminders.count { it.enabled }, measurements)'''
new='''            Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(Mint, Color(0xFF3A9D98)))), contentAlignment = Alignment.Center) { Icon(Icons.Default.Favorite, null, tint = Color(0xFF08201F), modifier = Modifier.size(23.dp)) }
                Column(Modifier.weight(1f).padding(start = 11.dp)) { Text("МОЁ ЗДОРОВЬЕ 360", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp); Text("Личный журнал здоровья", color = Muted, fontSize = 11.sp) }
                Surface(color = Mint.copy(alpha = 0.12f), shape = RoundedCornerShape(50)) { Text("●  ЛОКАЛЬНО", color = Mint, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) }
            }
            when (tab) {
                0 -> HomeScreen(measurements, medicines.count { it.active }, reminders, onOpenDiary = { tab = 1 }, onOpenReminders = { tab = 3 })'''
if old not in s: raise SystemExit('header pattern not found')
s=s.replace(old,new).replace('Text(label, fontSize = 9.sp)','Text(label, fontSize = 10.sp, fontWeight = if (tab == i) FontWeight.SemiBold else FontWeight.Normal)')
a=s.index('@Composable private fun HomeScreen('); b=s.index('private fun measurementValue',a)
home='''@Composable private fun HomeScreen(data: List<Measurement>, meds: Int, reminders: List<Reminder>, onOpenDiary: () -> Unit, onOpenReminders: () -> Unit) {
    val pressure=data.firstOrNull { it.type=="Давление" && it.value2!=null }
    val pulse=data.firstOrNull { it.type=="Пульс" }; val weight=data.firstOrNull { it.type=="Вес" }
    val next=reminders.filter { it.enabled }.minByOrNull { it.hour*60+it.minute }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement=Arrangement.spacedBy(12.dp), contentPadding=PaddingValues(bottom=18.dp)) {
        item { Card(Modifier.fillMaxWidth(), shape=RoundedCornerShape(26.dp), colors=CardDefaults.cardColors(containerColor=PanelRaised)) {
            Box(Modifier.background(Brush.linearGradient(listOf(Color(0xFF1E4847),Color(0xFF142B32),Color(0xFF18232B)))).padding(20.dp)) { Column {
                Row(verticalAlignment=Alignment.CenterVertically) { Text("ВАШЕ ЗДОРОВЬЕ",color=Mint,fontSize=10.sp,fontWeight=FontWeight.Bold,letterSpacing=1.sp); Spacer(Modifier.weight(1f)); Icon(Icons.Default.Favorite,null,tint=Mint,modifier=Modifier.size(25.dp)) }
                Text("Всё важное\\nв одном месте",fontSize=27.sp,lineHeight=31.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=15.dp))
                Text("Показатели, препараты и напоминания — только на этом устройстве.",color=Color(0xFFC0D5D4),fontSize=12.sp,lineHeight=18.sp,modifier=Modifier.padding(top=7.dp))
                Row(Modifier.padding(top=15.dp),verticalAlignment=Alignment.CenterVertically) { Icon(Icons.Default.Lock,null,tint=Mint,modifier=Modifier.size(15.dp)); Text("  История показателей и напоминания в одном месте",color=Mint,fontSize=11.sp) }
            } }
        } }
        item { Row(horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            MiniStat("ЗАПИСИ",data.size.toString(),Icons.Default.Favorite,Modifier.weight(1f)); MiniStat("ПРЕПАРАТЫ",meds.toString(),Icons.Default.Medication,Modifier.weight(1f)); MiniStat("НАПОМИНАНИЯ",reminders.count { it.enabled }.toString(),Icons.Default.Notifications,Modifier.weight(1f))
        } }
        item { Text("Последние показатели",fontSize=17.sp,fontWeight=FontWeight.Bold) }
        item { PressureHistoryCard(data) }
        item { if(pressure==null && pulse==null && weight==null) Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(20.dp)) {
            Column(Modifier.fillMaxWidth().padding(18.dp),horizontalAlignment=Alignment.CenterHorizontally) { Icon(Icons.Default.Favorite,null,tint=Mint,modifier=Modifier.size(34.dp)); Text("Пока нет измерений",fontWeight=FontWeight.SemiBold,modifier=Modifier.padding(top=8.dp)); Text("Добавьте первое значение — здесь появится сводка.",color=Muted,fontSize=12.sp); Button(onClick=onOpenDiary,modifier=Modifier.padding(top=10.dp)){Icon(Icons.Default.Add,null);Spacer(Modifier.width(6.dp));Text("Добавить запись")} }
        } else Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            pressure?.let { MetricCard("Давление",measurementValue(it),dateTime(it.measuredAt),Icons.Default.Favorite,Modifier.fillMaxWidth()) }
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) { pulse?.let { MetricCard("Пульс",measurementValue(it),"Последняя запись",Icons.Default.Favorite,Modifier.weight(1f)) }; weight?.let { MetricCard("Вес",measurementValue(it),"Последняя запись",Icons.Default.FitnessCenter,Modifier.weight(1f)) } }
        } }
        item { Row(horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            Button(onClick=onOpenDiary,modifier=Modifier.weight(1f),shape=RoundedCornerShape(15.dp)){Icon(Icons.Default.Add,null);Spacer(Modifier.width(6.dp));Text("Записать")}
            OutlinedButton(onClick=onOpenReminders,modifier=Modifier.weight(1f),shape=RoundedCornerShape(15.dp)){Icon(Icons.Default.Notifications,null);Spacer(Modifier.width(6.dp));Text("Напоминания")}
        } }
        item { Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(18.dp)) { Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
            Icon(Icons.Default.Alarm,null,tint=Mint,modifier=Modifier.size(22.dp)); Column(Modifier.weight(1f).padding(start=12.dp)){Text("Ближайшее напоминание",color=Muted,fontSize=11.sp);Text(next?.let { "${it.title} · ${String.format(Locale.getDefault(),"%02d:%02d",it.hour,it.minute)}" } ?: "Пока не настроено",fontWeight=FontWeight.SemiBold,fontSize=13.sp)}; IconButton(onClick=onOpenReminders){Icon(Icons.Default.ChevronRight,"Открыть",tint=Mint)}
        } } }
        item { Text("Недавняя история",fontSize=17.sp,fontWeight=FontWeight.Bold) }
        items(data.take(4)) { row -> Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(16.dp)) { Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically) { Column(Modifier.weight(1f)){Text(row.type,fontWeight=FontWeight.SemiBold,fontSize=13.sp);Text(dateTime(row.measuredAt),color=Muted,fontSize=10.sp)};Text(measurementValue(row),color=Mint,fontWeight=FontWeight.Bold,fontSize=15.sp) } } }
    }
}

@Composable private fun MiniStat(label:String,value:String,icon:androidx.compose.ui.graphics.vector.ImageVector,modifier:Modifier=Modifier) {
    Card(modifier,colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(17.dp)){Column(Modifier.fillMaxWidth().padding(11.dp)){Icon(icon,null,tint=Mint,modifier=Modifier.size(17.dp));Text(value,fontSize=22.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=6.dp));Text(label,color=Muted,fontSize=8.sp,fontWeight=FontWeight.Bold,maxLines=1)}}
}
@Composable private fun MetricCard(title:String,value:String,caption:String,icon:androidx.compose.ui.graphics.vector.ImageVector,modifier:Modifier) {
    Card(modifier,colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(19.dp)){Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically){Box(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(Mint.copy(alpha=.12f)),contentAlignment=Alignment.Center){Icon(icon,null,tint=Mint)};Column(Modifier.weight(1f).padding(start=11.dp)){Text(title,color=Muted,fontSize=11.sp);Text(value,fontSize=if(title=="Давление")22.sp else 17.sp,fontWeight=FontWeight.Bold);Text(caption,color=Muted,fontSize=10.sp)}}}
}

@Composable private fun PressureHistoryCard(data: List<Measurement>) {
    val rows = data.filter { it.type == "Давление" && it.value2 != null }.take(5)
    Card(Modifier.fillMaxWidth(), colors=CardDefaults.cardColors(containerColor=Panel), shape=RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Icon(Icons.Default.ShowChart, null, tint=Mint, modifier=Modifier.size(20.dp))
                Text("  Динамика давления", fontWeight=FontWeight.Bold, fontSize=15.sp)
                Spacer(Modifier.weight(1f))
                Text(rows.size.toString() + " записей", color=Muted, fontSize=10.sp)
            }
            Text("Последние измерения из вашего дневника", color=Muted, fontSize=11.sp, modifier=Modifier.padding(top=4.dp,bottom=8.dp))
            if (rows.isEmpty()) {
                Text("Добавьте измерение давления — история появится здесь.", color=Muted, fontSize=12.sp)
            } else {
                rows.forEachIndexed { index, row ->
                    Row(Modifier.fillMaxWidth().padding(vertical=7.dp), verticalAlignment=Alignment.CenterVertically) {
                        Box(Modifier.size(7.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if(index==0) Mint else Muted))
                        Column(Modifier.weight(1f).padding(start=10.dp)) {
                            Text(measurementValue(row), fontWeight=FontWeight.SemiBold, fontSize=14.sp)
                            Text(dateTime(row.measuredAt), color=Muted, fontSize=10.sp)
                        }
                        if(index==0) Text("ПОСЛЕДНЕЕ", color=Mint, fontSize=9.sp, fontWeight=FontWeight.Bold)
                    }
                    if(index != rows.lastIndex) Divider(color=Muted.copy(alpha=.15f))
                }
            }
        }
    }
}


'''
s=s[:a]+home+s[b:]
p.write_text(s)
m=root/'app/src/main/AndroidManifest.xml'; x=m.read_text().replace('android:label="Моё здоровье 360"','android:label="Моё здоровье 360" android:icon="@mipmap/ic_launcher" android:roundIcon="@mipmap/ic_launcher_round"'); m.write_text(x)
g=root/'app/build.gradle.kts'; x=g.read_text().replace('versionCode = 1','versionCode = 3').replace('versionName = "1.0.0"','versionName = "1.2.0"'); g.write_text(x)
r=root/'app/src/main/res'; (r/'mipmap-anydpi-v26').mkdir(parents=True,exist_ok=True); (r/'drawable').mkdir(parents=True,exist_ok=True); (r/'values').mkdir(parents=True,exist_ok=True)
(r/'values/colors.xml').write_text('<resources><color name="ic_launcher_background">#0B171A</color></resources>\n')
(r/'drawable/ic_launcher_foreground.xml').write_text('''<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108"><path android:fillColor="#76E4CF" android:pathData="M54,83 C49,78 23,60 23,42 C23,29 32,21 43,21 C49,21 53,25 54,31 C57,25 62,21 69,21 C81,21 88,30 88,42 C88,60 63,78 54,83 Z"/><path android:fillColor="#0B2526" android:pathData="M18,53 L37,53 L44,42 L53,66 L62,47 L68,55 L91,55 L91,60 L65,60 L62,56 L53,78 L44,54 L40,59 L18,59 Z"/></vector>\n''')
adaptive='<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android"><background android:drawable="@color/ic_launcher_background"/><foreground android:drawable="@drawable/ic_launcher_foreground"/></adaptive-icon>\n'
(r/'mipmap-anydpi-v26/ic_launcher.xml').write_text(adaptive); (r/'mipmap-anydpi-v26/ic_launcher_round.xml').write_text(adaptive)
