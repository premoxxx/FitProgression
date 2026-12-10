package com.example.workoutplanner

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

private enum class Lang { CZ, EN }
private enum class Level(val base: Int, val cz: String, val en: String) {
    BEGINNER(8, "Začátečník", "Beginner"),
    INTERMEDIATE(10, "Středně pokročilý", "Intermediate"),
    ADVANCED(12, "Pokročilý", "Advanced")
}
private data class Exercise(val image: Int, val cz: String, val en: String)
private data class Routine(val cz: String, val en: String, val exercises: List<Exercise>)

private data class TimerUi(
    val stage: String = "IDLE",
    val exerciseIndex: Int = 0,
    val setIndex: Int = 0,
    val secondsLeft: Int = 0,
    val totalSeconds: Int = 0,
    val paused: Boolean = false
)

class MainActivity : ComponentActivity() {
    private val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private var timerState by mutableStateOf(TimerUi())

    private val timerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != WorkoutTimerService.ACTION_STATE) return
            timerState = TimerUi(
                stage = intent.getStringExtra(WorkoutTimerService.EXTRA_STAGE) ?: "IDLE",
                exerciseIndex = intent.getIntExtra(WorkoutTimerService.EXTRA_EXERCISE, 0),
                setIndex = intent.getIntExtra(WorkoutTimerService.EXTRA_SET, 0),
                secondsLeft = intent.getIntExtra(WorkoutTimerService.EXTRA_LEFT, 0),
                totalSeconds = intent.getIntExtra(WorkoutTimerService.EXTRA_TOTAL, 0),
                paused = intent.getBooleanExtra(WorkoutTimerService.EXTRA_PAUSED, false)
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        ContextCompat.registerReceiver(this, timerReceiver, IntentFilter(WorkoutTimerService.ACTION_STATE), ContextCompat.RECEIVER_NOT_EXPORTED)
        setContent { FitProgressionApp(timerState) }
    }

    override fun onDestroy() {
        unregisterReceiver(timerReceiver)
        super.onDestroy()
    }
}

private fun formatTime(total: Int): String = "%02d:%02d".format(total / 60, total % 60)

@Composable
private fun FitProgressionApp(timer: TimerUi) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("fit_progression", Context.MODE_PRIVATE) }
    var languageCode by rememberSaveable { mutableStateOf(prefs.getString("language", "CZ") ?: "CZ") }
    val cz = languageCode == "CZ"
    var levelName by rememberSaveable { mutableStateOf(prefs.getString("level", "BEGINNER") ?: "BEGINNER") }
    var routineIndex by rememberSaveable { mutableIntStateOf(prefs.getInt("routine", 0).coerceIn(0, 4)) }
    var tempo by rememberSaveable { mutableIntStateOf(prefs.getInt("tempo", 2).coerceIn(1, 4)) }
    var restSeconds by rememberSaveable { mutableIntStateOf(prefs.getInt("rest", 30).coerceIn(5, 180)) }
    var screen by rememberSaveable { mutableStateOf("HOME") }
    var showWeekReview by rememberSaveable { mutableStateOf(false) }
    var calendarMonthText by rememberSaveable { mutableStateOf(java.time.YearMonth.now().toString()) }
    var selectedExerciseIndex by rememberSaveable { mutableIntStateOf(0) }
    var completedWorkouts by rememberSaveable { mutableIntStateOf(prefs.getInt("completed", 0)) }
    var effortRating by rememberSaveable { mutableIntStateOf(3) }
    var challengeRefresh by remember { mutableIntStateOf(0) }
    var challengeExercise by rememberSaveable { mutableStateOf("KLIKY") }
    var challengeCount by rememberSaveable { mutableStateOf("") }
    var challengeEditing by remember { mutableStateOf<String?>(null) }
    var challengeDialog by rememberSaveable { mutableStateOf(false) }
    val trainingWeek = completedWorkouts / 5 + 1
    val trainingDay = completedWorkouts % 5
    val level = runCatching { Level.valueOf(levelName) }.getOrDefault(Level.BEGINNER)
    val dayPattern = listOf(8, 9, 10, 9, 10)
    val deload = trainingWeek % 4 == 0
    val plannedReps = (level.base + dayPattern[trainingDay] - 8 + (trainingWeek - 1) - if (deload) 3 else 0).coerceIn(6, 30)
    val workoutDates = prefs.getStringSet("workout_dates", emptySet()) ?: emptySet()
    val sessionLog = prefs.getStringSet("session_log", emptySet()) ?: emptySet()
    val totalWorkoutSeconds = prefs.getInt("total_seconds", 0)
    val weeklyDone = workoutDates.count { runCatching { java.time.LocalDate.parse(it).isAfter(java.time.LocalDate.now().minusDays(7)) }.getOrDefault(false) }

    val routines = remember {
        listOf(
            Routine("START · Základy", "START · Basics", listOf(
                Exercise(R.drawable.exercise_squat, "Dřep", "Squat"),
                Exercise(R.drawable.exercise_incline_pushup, "Klik o vyvýšenou oporu", "Incline Push-up"),
                Exercise(R.drawable.exercise_bird_dog, "Bird dog", "Bird Dog")
            )),
            Routine("BODYWEIGHT · Vlastní váha", "BODYWEIGHT · Bodyweight", listOf(
                Exercise(R.drawable.exercise_squat, "Dřep", "Squat"),
                Exercise(R.drawable.exercise_pushup, "Klik", "Push-up"),
                Exercise(R.drawable.exercise_reverse_lunge, "Výpad vzad", "Reverse Lunge")
            )),
            Routine("RESISTANCE · Odporové gumy", "RESISTANCE · Bands", listOf(
                Exercise(R.drawable.exercise_band_row, "Přítahy gumy", "Resistance Band Row"),
                Exercise(R.drawable.exercise_band_pull_apart, "Rozpažování s gumou", "Band Pull-apart"),
                Exercise(R.drawable.exercise_band_press, "Tlaky gumy nad hlavu", "Band Overhead Press")
            )),
            Routine("KETTLEBELL · Síla", "KETTLEBELL · Strength", listOf(
                Exercise(R.drawable.exercise_goblet_squat, "Goblet dřep", "Goblet Squat"),
                Exercise(R.drawable.exercise_kb_deadlift, "Mrtvý tah s kettlebellem", "Kettlebell Deadlift"),
                Exercise(R.drawable.exercise_kb_row, "Přítah kettlebellu", "Kettlebell Row")
            )),
            Routine("HYBRID · Celé tělo", "HYBRID · Full Body", listOf(
                Exercise(R.drawable.exercise_glute_bridge, "Most", "Glute Bridge"),
                Exercise(R.drawable.exercise_floor_press, "Tlak vleže s kettlebellem", "Kettlebell Floor Press"),
                Exercise(R.drawable.exercise_farmers_carry, "Farmářská chůze", "Farmer's Carry")
            ))
        )
    }

    val routine = routines[routineIndex]
    val currentExerciseIndex = timer.exerciseIndex.coerceIn(0, 2)
    val currentExercise = routine.exercises[currentExerciseIndex]
    val reps = plannedReps
    val isRunning = timer.stage == "EXERCISE" || timer.stage == "REST"
    val activeWorkout = timer.stage != "IDLE" && timer.stage != "DONE"

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF9BE15D),
            secondary = Color(0xFF7CCBFF),
            background = Color(0xFF10151D),
            surface = Color(0xFF1B2430),
            onPrimary = Color(0xFF14200C),
            onBackground = Color(0xFFF2F5F8),
            onSurface = Color(0xFFF2F5F8)
        )
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (screen != "HOME") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("FIT PROGRESSION", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp)
                            Text(if (cz) "SILNĚJŠÍ KAŽDÝ TRÉNINK" else "STRONGER EVERY WORKOUT", fontSize = 10.sp, color = Color.LightGray)
                        }
                        Row {
                            TextButton(onClick = { languageCode = "CZ"; prefs.edit().putString("language", "CZ").apply() }) { Text("CZ", color = if (cz) MaterialTheme.colorScheme.primary else Color.Gray) }
                            TextButton(onClick = { languageCode = "EN"; prefs.edit().putString("language", "EN").apply() }) { Text("EN", color = if (!cz) MaterialTheme.colorScheme.primary else Color.Gray) }
                        }
                    }
                }

                if (!activeWorkout && timer.stage != "DONE" && screen == "HOME") {
                    Card(
                        modifier = Modifier.fillMaxWidth().height(270.dp),
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF05080B))
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            Image(
                                painter = painterResource(R.drawable.hero_fitness),
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                            Box(
                                Modifier.fillMaxSize().background(
                                    androidx.compose.ui.graphics.Brush.verticalGradient(
                                        0f to Color(0x08000000),
                                        0.48f to Color(0x18000000),
                                        1f to Color(0xF0000000)
                                    )
                                )
                            )
                            Column(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 18.dp, vertical = 13.dp),
                                verticalArrangement = Arrangement.spacedBy(0.dp)
                            ) {
                                Text("FIT", fontSize = 38.sp, lineHeight = 38.sp, fontWeight = FontWeight.Black, color = Color.White, letterSpacing = 2.sp)
                                Text("PROGRESSION", fontSize = 27.sp, lineHeight = 29.sp, fontWeight = FontWeight.Black, color = Color(0xFF9BE15D), letterSpacing = 0.2.sp)
                                Text(
                                    if (cz) "Trénink, který tě posouvá dál" else "Training that moves you forward",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(top = 5.dp)
                                )
                            }
                        }
                    }

                    Button(
                        onClick = {
                            val intent = Intent(context, WorkoutTimerService::class.java).apply {
                                action = WorkoutTimerService.ACTION_START
                                putExtra(WorkoutTimerService.EXTRA_REPS, reps)
                                putExtra(WorkoutTimerService.EXTRA_TEMPO, tempo)
                                putExtra(WorkoutTimerService.EXTRA_REST, restSeconds)
                                putExtra(WorkoutTimerService.EXTRA_ROUTINE, routineIndex)
                                putExtra(WorkoutTimerService.EXTRA_LEVEL, level.name)
                            }
                            ContextCompat.startForegroundService(context, intent)
                            screen = "WORKOUT"
                        },
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF9BEA24)),
                        shape = RoundedCornerShape(15.dp),
                        contentPadding = PaddingValues(horizontal = 18.dp)
                    ) {
                        Text("▶", color = Color(0xFF10170B), fontSize = 18.sp)
                        Spacer(Modifier.width(12.dp))
                        Text(if (cz) "Spustit trénink" else "Start workout", color = Color(0xFF10170B), fontWeight = FontWeight.Black, fontSize = 16.sp)
                        Spacer(Modifier.weight(1f))
                        Text("›", color = Color(0xFF10170B), fontSize = 27.sp)
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        listOf(
                            Triple("▥", if (cz) "Statistiky" else "Stats", "STATS"),
                            Triple("✦", if (cz) "Výzva" else "Challenge", "CHALLENGE"),
                            Triple("⚙", if (cz) "Nastavení" else "Settings", "SETTINGS"),
                            Triple("ⓘ", if (cz) "Info" else "Info", "INFO")
                        ).forEach { item ->
                            Card(
                                modifier = Modifier.weight(1f).clickable { screen = item.third },
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222A)),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Column(
                                    Modifier.fillMaxWidth().padding(vertical = 10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(item.first, color = Color(0xFF9BE15D), fontSize = 21.sp)
                                    Text(item.second, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(if (cz) "Vyber program" else "Choose a program", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        TextButton(onClick = { screen = "PROGRAM" }, contentPadding = PaddingValues(0.dp)) {
                            Text(if (cz) "Zobrazit vše ›" else "See all ›", color = Color(0xFF9BE15D), fontSize = 11.sp)
                        }
                    }

                    routines.forEachIndexed { index, item ->
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable {
                                routineIndex = index
                                prefs.edit().putInt("routine", index).apply()
                                screen = "PROGRAM"
                            },
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF171D22)),
                            shape = RoundedCornerShape(16.dp),
                            border = androidx.compose.foundation.BorderStroke(
                                if (index == routineIndex) 1.5.dp else 0.5.dp,
                                if (index == routineIndex) Color(0xFF9BE15D) else Color(0xFF35404A)
                            )
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(11.dp)
                            ) {
                                Image(
                                    painter = painterResource(item.exercises.first().image),
                                    contentDescription = null,
                                    modifier = Modifier.size(62.dp).background(Color(0xFF10151D), RoundedCornerShape(10.dp)),
                                    contentScale = ContentScale.Crop
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(if (cz) item.cz else item.en, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text(
                                        if (cz) "${item.exercises.size} cviky · 3 série · ${level.base} opakování" else "${item.exercises.size} exercises · 3 sets · ${level.base} reps",
                                        color = Color.LightGray,
                                        fontSize = 10.sp
                                    )
                                }
                                Text("›", color = Color(0xFF9BE15D), fontSize = 25.sp)
                            }
                        }
                    }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF171D22)),
                        shape = RoundedCornerShape(15.dp)
                    ) {
                        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("🏆", fontSize = 25.sp)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(if (cz) "Tvůj pokrok" else "Your progress", color = Color(0xFF9BE15D), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text(if (cz) "$completedWorkouts dokončených tréninků" else "$completedWorkouts completed workouts", color = Color.LightGray, fontSize = 10.sp)
                                    Text(if (cz) "🔥 ${completedWorkouts / 5} dokončených týdnů · pokračuj dál!" else "🔥 ${completedWorkouts / 5} weeks completed · keep going!", color = Color(0xFFB8E88C), fontSize = 10.sp)
                                }
                                Text("${totalWorkoutSeconds / 3600} h ${(totalWorkoutSeconds % 3600) / 60} min", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            val phaseProgress = completedWorkouts % 5
                            val progress = phaseProgress / 5f
                            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(7.dp), color = Color(0xFF9BE15D), trackColor = Color(0xFF35404A))
                            Text(if (cz) "Týden $trainingWeek · ${level.cz} · $reps opakování na cvik" else "Week $trainingWeek · ${level.en} · $reps reps per exercise", color = Color.LightGray, fontSize = 10.sp)
                            Text(if (cz) "Do dalšího týdne: ${5 - phaseProgress} tréninků. Po každém dokončeném týdnu se zvýší počet opakování." else "Next week in ${5 - phaseProgress} workouts. Reps increase after each completed training week.", color = Color(0xFFB8E88C), fontSize = 10.sp)
                        }
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF202A1B)), shape = RoundedCornerShape(15.dp)) {
                        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(if (cz) "TÝDENNÍ PLÁN · TÝDEN $trainingWeek" else "WEEKLY PLAN · WEEK $trainingWeek", color = Color(0xFFB8E88C), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(if (cz) "Stejný program každý tréninkový den. Dnes: ${listOf("Pondělí","Úterý","Středa","Čtvrtek","Pátek")[trainingDay]} · $plannedReps opakování × 3 série" else "Same program each training day. Today: Day ${trainingDay + 1} · $plannedReps reps × 3 sets", color = Color.White, fontSize = 11.sp)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                (0..4).forEach { day ->
                                    val todayReps = (level.base + dayPattern[day] - 8 + (trainingWeek - 1) - if (deload) 3 else 0).coerceIn(6,30)
                                    val done = day < trainingDay
                                    val today = day == trainingDay
                                    Column(Modifier.weight(1f).background(if (done) Color(0xFF35523A) else if (today) Color(0xFF9BE15D) else Color(0xFF303A45), RoundedCornerShape(9.dp)).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(listOf("PO","ÚT","ST","ČT","PÁ")[day], color = if (today) Color.Black else Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                        Text("$todayReps", color = if (today) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                        Text(if (done) "✓" else if (today) "DNES" else "•", color = if (today) Color.Black else Color.LightGray, fontSize = 8.sp)
                                    }
                                }
                            }
                            Text(if (cz) "SO–NE: regenerace. Po dokončení 5 tréninků se uzavře týden." else "SAT–SUN: recovery. Complete 5 workouts to finish the week.", color = Color(0xFFB8E88C), fontSize = 10.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                FilterChip(selected = level == Level.BEGINNER, onClick = { levelName = "BEGINNER"; prefs.edit().putString("level", "BEGINNER").apply() }, label = { Text(if (cz) "Začátečník" else "Beginner") })
                                FilterChip(selected = level == Level.INTERMEDIATE, onClick = { levelName = "INTERMEDIATE"; prefs.edit().putString("level", "INTERMEDIATE").apply() }, label = { Text(if (cz) "Střední" else "Intermediate") })
                                FilterChip(selected = level == Level.ADVANCED, onClick = { levelName = "ADVANCED"; prefs.edit().putString("level", "ADVANCED").apply() }, label = { Text(if (cz) "Pokročilý" else "Advanced") })
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(if (cz) "Tréninkový kalendář" else "Workout calendar", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        TextButton(onClick = { screen = "STATS" }, contentPadding = PaddingValues(0.dp)) { Text("Report ›", color = Color(0xFF9BE15D), fontSize = 11.sp) }
                    }
                    Text(if (cz) "PO–PÁ trénink · SO–NE regenerace" else "MON–FRI training · SAT–SUN recovery", color = Color.LightGray, fontSize = 10.sp)
                    val today = java.time.LocalDate.now()
                    val monday = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
                    val savedDates = prefs.getStringSet("workout_dates", emptySet()) ?: emptySet()
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171D22)), shape = RoundedCornerShape(15.dp)) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 5.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                            (0..6).forEach { dayOffset ->
                                val date = monday.plusDays(dayOffset.toLong())
                                val isDone = date.toString() in savedDates
                                val isToday = date == today
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Text(
                                        if (cz) listOf("PO", "ÚT", "ST", "ČT", "PÁ", "SO", "NE")[dayOffset] else listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")[dayOffset],
                                        color = Color.LightGray, fontSize = 9.sp
                                    )
                                    Box(
                                        Modifier.size(32.dp).background(
                                            when { isDone -> Color(0xFF9BE15D); isToday -> Color(0xFF354A2B); else -> Color(0xFF28313A) },
                                            RoundedCornerShape(50)
                                        ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("${date.dayOfMonth}", color = if (isDone) Color.Black else Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                    if (isDone) Text("✓", color = Color(0xFF9BE15D), fontSize = 10.sp) else Spacer(Modifier.height(10.dp))
                                }
                            }
                        }
                    }
                    val month = java.time.YearMonth.parse(calendarMonthText)
                    val monthOffset = month.atDay(1).dayOfWeek.value - 1
                    val calendarCells = (0 until (((monthOffset + month.lengthOfMonth() + 6) / 7) * 7)).map { cell ->
                        if (cell < monthOffset || cell >= monthOffset + month.lengthOfMonth()) null
                        else month.atDay(cell - monthOffset + 1)
                    }
                    val currentStreak = run {
                        var cursor = java.time.LocalDate.now()
                        if (cursor.toString() !in savedDates) cursor = cursor.minusDays(1)
                        var count = 0
                        while (cursor.toString() in savedDates) {
                            count++
                            cursor = cursor.minusDays(1)
                        }
                        count
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171D22)), shape = RoundedCornerShape(15.dp)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Column {
                                    Text(if (cz) "KALENDÁŘ AKTIVITY" else "ACTIVITY CALENDAR", color = Color(0xFF9BE15D), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    Text(if (cz) "🔥 Série: $currentStreak dní" else "🔥 Streak: $currentStreak days", color = Color(0xFFB8E88C), fontSize = 10.sp)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { calendarMonthText = month.minusMonths(1).toString() }, contentPadding = PaddingValues(horizontal = 3.dp)) { Text("‹", color = Color.White, fontSize = 20.sp) }
                                    Text("${month.monthValue}/${month.year}", color = Color.White, fontSize = 11.sp)
                                    TextButton(onClick = { calendarMonthText = month.plusMonths(1).toString() }, contentPadding = PaddingValues(horizontal = 3.dp)) { Text("›", color = Color.White, fontSize = 20.sp) }
                                }
                            }
                            Row(Modifier.fillMaxWidth()) {
                                (if (cz) listOf("PO","ÚT","ST","ČT","PÁ","SO","NE") else listOf("MO","TU","WE","TH","FR","SA","SU")).forEach { day ->
                                    Text(day, modifier = Modifier.weight(1f), textAlign = TextAlign.Center, color = Color.LightGray, fontSize = 9.sp)
                                }
                            }
                            calendarCells.chunked(7).forEach { week ->
                                Row(Modifier.fillMaxWidth()) {
                                    week.forEach { date ->
                                        val done = date != null && date.toString() in savedDates
                                        val isToday = date == java.time.LocalDate.now()
                                        Box(
                                            Modifier.weight(1f).aspectRatio(1f).padding(2.dp)
                                                .background(if (date == null) Color.Transparent else if (done) Color(0xFF9BE15D) else if (isToday) Color(0xFF354A2B) else Color(0xFF28313A), RoundedCornerShape(8.dp)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (date != null) Text("${date.dayOfMonth}", color = if (done) Color.Black else Color.White, fontSize = 10.sp, fontWeight = if (isToday || done) FontWeight.Bold else FontWeight.Normal)
                                        }
                                    }
                                }
                            }
                            Text(if (cz) "Zelená = splněný trénink · sobota a neděle = regenerace" else "Green = completed workout · Saturday and Sunday = recovery", color = Color.LightGray, fontSize = 9.sp)
                        }
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF202A1B)), shape = RoundedCornerShape(15.dp)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text(if (cz) "TVÉ MILNÍKY" else "YOUR ACHIEVEMENTS", color = Color(0xFFB8E88C), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                listOf(5, 10, 25, 50, 100).forEach { goal ->
                                    val unlocked = completedWorkouts >= goal
                                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(if (unlocked) "🏆" else "🔒", fontSize = 20.sp)
                                        Text("$goal", color = if (unlocked) Color(0xFF9BE15D) else Color.Gray, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                        Text(if (cz) "tréninků" else "workouts", color = Color.LightGray, fontSize = 8.sp)
                                    }
                                }
                            }
                            Text(if (cz) "Další milník: ${listOf(5,10,25,50,100).firstOrNull { it > completedWorkouts } ?: 100} tréninků" else "Next milestone: ${listOf(5,10,25,50,100).firstOrNull { it > completedWorkouts } ?: 100} workouts", color = Color.LightGray, fontSize = 10.sp)
                        }
                    }
                    Text(
                        if (cz) "Úroveň: ${level.cz}" else "Level: ${level.en}",
                        color = Color.LightGray,
                        fontSize = 11.sp,
                        modifier = Modifier.clickable { screen = "SETTINGS" }
                    )

                } else if (!activeWorkout && timer.stage != "DONE" && screen == "PROGRAM") {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TextButton(onClick = { screen = "HOME" }) {
                            Text("‹  ${if (cz) "Zpět" else "Back"}", color = Color(0xFF9BE15D))
                        }
                        Text(if (cz) "PROGRAM" else "PROGRAM", color = Color.LightGray, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        TextButton(onClick = { screen = "HOME" }) { Text("♡", color = Color.White, fontSize = 19.sp) }
                    }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222A)),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Image(
                                painter = painterResource(R.drawable.exercise_goblet_squat),
                                contentDescription = null,
                                modifier = Modifier.size(66.dp).background(Color(0xFF10151D), RoundedCornerShape(12.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Column {
                                Text(if (cz) routine.cz else routine.en, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text(
                                    if (cz) "3 cviky · 3 série · $reps opakování dnes" else "3 exercises · 3 sets · $reps reps today",
                                    color = Color.LightGray,
                                    fontSize = 10.sp
                                )
                            }
                        }
                    }
                    Text(if (cz) "Seznam cviků" else "Exercise list", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    routine.exercises.forEachIndexed { index, exercise ->
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable { selectedExerciseIndex = index; screen = "EXERCISE" },
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222A)),
                            shape = RoundedCornerShape(15.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(11.dp)
                            ) {
                                Box(
                                    Modifier.size(22.dp).background(Color(0xFF9BE15D), RoundedCornerShape(50)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("${index + 1}", color = Color(0xFF15200D), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                                Image(
                                    painter = painterResource(exercise.image),
                                    contentDescription = if (cz) exercise.cz else exercise.en,
                                    modifier = Modifier.size(width = 88.dp, height = 66.dp).background(Color(0xFF10151D), RoundedCornerShape(9.dp)),
                                    contentScale = ContentScale.Crop
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(if (cz) exercise.cz else exercise.en, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "$reps ${if (cz) "opakování" else "reps"}",
                                        color = Color.LightGray,
                                        fontSize = 10.sp
                                    )
                                    Text("${tempo} s ${if (cz) "tempo" else "tempo"}", color = Color.LightGray, fontSize = 9.sp)
                                }
                                Text("›", color = Color.White, fontSize = 22.sp)
                            }
                        }
                    }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF202A1B)),
                        shape = RoundedCornerShape(13.dp)
                    ) {
                        Text(
                            if (cz) "💡 Tip\nUdržuj správnou techniku a dodržuj tempo." else "💡 Tip\nKeep good form and follow the tempo.",
                            color = Color(0xFFB8E88C),
                            fontSize = 11.sp,
                            modifier = Modifier.fillMaxWidth().padding(13.dp)
                        )
                    }
                    Button(
                        onClick = {
                            val intent = Intent(context, WorkoutTimerService::class.java).apply {
                                action = WorkoutTimerService.ACTION_START
                                putExtra(WorkoutTimerService.EXTRA_REPS, reps)
                                putExtra(WorkoutTimerService.EXTRA_TEMPO, tempo)
                                putExtra(WorkoutTimerService.EXTRA_REST, restSeconds)
                                putExtra(WorkoutTimerService.EXTRA_ROUTINE, routineIndex)
                                putExtra(WorkoutTimerService.EXTRA_LEVEL, level.name)
                            }
                            ContextCompat.startForegroundService(context, intent)
                            screen = "WORKOUT"
                        },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF9BE15D))
                    ) { Text(if (cz) "SPUSTIT TRÉNINK" else "START WORKOUT", color = Color(0xFF10170B), fontWeight = FontWeight.Bold) }

                } else if (!activeWorkout && timer.stage != "DONE" && screen == "EXERCISE") {
                    val exercise = routine.exercises[selectedExerciseIndex.coerceIn(0, 2)]
                    TextButton(onClick = { screen = "PROGRAM" }) { Text("‹  ${if (cz) "Zpět na program" else "Back to program"}", color = Color(0xFF9BE15D)) }
                    Image(
                        painter = painterResource(exercise.image),
                        contentDescription = if (cz) exercise.cz else exercise.en,
                        modifier = Modifier.fillMaxWidth().height(240.dp),
                        contentScale = ContentScale.Fit
                    )
                    Text(if (cz) exercise.cz else exercise.en, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                    Text("${reps} ${if (cz) "opakování" else "reps"} · 3 ${if (cz) "série" else "sets"} · ${tempo}s", color = Color(0xFF9BE15D))
                    Button(onClick = { screen = "PROGRAM" }, modifier = Modifier.fillMaxWidth()) { Text(if (cz) "ZPĚT NA CVIKY" else "BACK TO EXERCISES") }

                } else if (!activeWorkout && timer.stage != "DONE" && screen == "CHALLENGE") {
                    val challengeNames = listOf("KLIKY", "DŘEPY", "SWING")
                    val challengeLabels = if (cz) listOf("Kliky", "Dřepy", "Kettlebell swing") else listOf("Push-ups", "Squats", "Kettlebell swing")
                    val challengeColors = listOf(Color(0xFF9BE15D), Color(0xFF55B8FF), Color(0xFFFFB45C))
                    val rawEntries = remember(challengeRefresh) { (prefs.getStringSet("challenge_log", emptySet()) ?: emptySet()).toList() }
                    val entries = rawEntries.mapNotNull { raw ->
                        val p = raw.split("|")
                        val stamp = p.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
                        val exercise = p.getOrNull(1) ?: return@mapNotNull null
                        val count = p.getOrNull(2)?.toIntOrNull() ?: return@mapNotNull null
                        if (exercise !in challengeNames || count <= 0) null else Triple(stamp, exercise, count)
                    }.sortedByDescending { it.first }
                    val todayKey = java.time.LocalDate.now().toString()
                    val todayEntries = entries.filter { java.time.Instant.ofEpochMilli(it.first).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString() == todayKey }
                    val chartDays = (13 downTo 0).map { java.time.LocalDate.now().minusDays(it.toLong()) }
                    TextButton(onClick = { screen = "HOME" }) { Text("‹  ${if (cz) "Zpět" else "Back"}", color = Color(0xFF9BE15D)) }
                    Text(if (cz) "VÝZVA · DENNÍ CVIČENÍ" else "CHALLENGE · DAILY EXERCISES", color = Color.White, fontWeight = FontWeight.Black, fontSize = 21.sp)
                    Text(if (cz) "Zapisuj každou sérii během dne. Jeden cvik můžeš přidat opakovaně." else "Log every set during the day. Add the same exercise multiple times.", color = Color.LightGray, fontSize = 12.sp)
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222A)), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Text(if (cz) "Přidat aktivitu" else "Add activity", color = Color(0xFF9BE15D), fontWeight = FontWeight.Bold)
                            var expandedExercise by remember { mutableStateOf(false) }
                            Box {
                                OutlinedButton(onClick = { expandedExercise = true }, modifier = Modifier.fillMaxWidth()) {
                                    Text(challengeLabels[challengeNames.indexOf(challengeExercise).coerceAtLeast(0)])
                                }
                                DropdownMenu(expanded = expandedExercise, onDismissRequest = { expandedExercise = false }) {
                                    challengeNames.forEachIndexed { index, key ->
                                        DropdownMenuItem(text = { Text(challengeLabels[index]) }, onClick = { challengeExercise = key; expandedExercise = false })
                                    }
                                }
                            }
                            OutlinedTextField(value = challengeCount, onValueChange = { challengeCount = it.filter(Char::isDigit).take(5) }, modifier = Modifier.fillMaxWidth(), label = { Text(if (cz) "Počet opakování" else "Number of reps") }, singleLine = true)
                            Button(onClick = {
                                val count = challengeCount.toIntOrNull()
                                if (count != null && count > 0) {
                                    val updated = (prefs.getStringSet("challenge_log", emptySet()) ?: emptySet()).toMutableSet()
                                    updated.add("${System.currentTimeMillis()}|$challengeExercise|$count")
                                    prefs.edit().putStringSet("challenge_log", updated).apply()
                                    challengeCount = ""
                                    challengeRefresh++
                                }
                            }, modifier = Modifier.fillMaxWidth(), enabled = (challengeCount.toIntOrNull() ?: 0) > 0) { Text(if (cz) "ULOŽIT ZÁZNAM" else "SAVE ENTRY") }
                        }
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222A)), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(if (cz) "DNEŠNÍ SOUČET" else "TODAY'S TOTAL", color = Color(0xFF9BE15D), fontWeight = FontWeight.Bold)
                            challengeNames.forEachIndexed { index, key ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(challengeLabels[index], color = Color.White)
                                    Text("${todayEntries.filter { it.second == key }.sumOf { it.third }}", color = challengeColors[index], fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222A)), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(if (cz) "VÝVOJ ZA POSLEDNÍCH 14 DNÍ" else "LAST 14 DAYS", color = Color(0xFF9BE15D), fontWeight = FontWeight.Bold)
                            Canvas(Modifier.fillMaxWidth().height(190.dp)) {
                                val maxValue = challengeNames.maxOf { key ->
                                    chartDays.maxOf { day -> entries.filter { it.second == key && java.time.Instant.ofEpochMilli(it.first).atZone(java.time.ZoneId.systemDefault()).toLocalDate() == day }.sumOf { it.third } }
                                }.coerceAtLeast(1)
                                val left = 12f
                                val top = 12f
                                val w = size.width - 24f
                                val h = size.height - 24f
                                for (grid in 0..4) {
                                    val y = top + h * grid / 4f
                                    drawLine(Color(0xFF35404A), Offset(left, y), Offset(left + w, y), 1f)
                                }
                                challengeNames.forEachIndexed { seriesIndex, key ->
                                    val values = chartDays.map { day -> entries.filter { it.second == key && java.time.Instant.ofEpochMilli(it.first).atZone(java.time.ZoneId.systemDefault()).toLocalDate() == day }.sumOf { it.third } }
                                    val path = Path()
                                    values.forEachIndexed { index, value ->
                                        val x = left + w * index / (values.size - 1).toFloat()
                                        val y = top + h - value.toFloat() / maxValue * h
                                        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                                    }
                                    drawPath(path, challengeColors[seriesIndex], style = Stroke(width = 3.5f))
                                    values.forEachIndexed { index, value ->
                                        if (value > 0) drawCircle(challengeColors[seriesIndex], 4f, Offset(left + w * index / (values.size - 1).toFloat(), top + h - value.toFloat() / maxValue * h))
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                challengeNames.forEachIndexed { index, _ ->
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Box(Modifier.size(9.dp).background(challengeColors[index], RoundedCornerShape(50)))
                                        Text(challengeLabels[index], color = Color.LightGray, fontSize = 9.sp)
                                    }
                                }
                            }
                            Text(if (cz) "Každá barevná křivka ukazuje denní součet jednoho cviku." else "Each colored line shows the daily total for one exercise.", color = Color.Gray, fontSize = 10.sp)
                        }
                    }
                    Text(if (cz) "Dnešní záznamy · lze upravit nebo smazat" else "Today's entries · edit or delete", color = Color.White, fontWeight = FontWeight.Bold)
                    if (todayEntries.isEmpty()) Text(if (cz) "Zatím tu dnes nic není." else "No entries today yet.", color = Color.LightGray, fontSize = 12.sp)
                    todayEntries.forEach { entry ->
                        val label = challengeLabels[challengeNames.indexOf(entry.second).coerceAtLeast(0)]
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222A)), shape = RoundedCornerShape(12.dp)) {
                            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(label, color = Color.White, fontWeight = FontWeight.SemiBold)
                                    Text("${java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(entry.first))} · ${entry.third} ${if (cz) "opakování" else "reps"}", color = Color.LightGray, fontSize = 11.sp)
                                }
                                TextButton(onClick = {
                                    challengeEditing = "${entry.first}|${entry.second}|${entry.third}"
                                    challengeExercise = entry.second
                                    challengeCount = entry.third.toString()
                                    challengeDialog = true
                                }) { Text(if (cz) "UPRAVIT" else "EDIT", color = Color(0xFF9BE15D), fontSize = 10.sp) }
                                TextButton(onClick = {
                                    val updated = (prefs.getStringSet("challenge_log", emptySet()) ?: emptySet()).toMutableSet()
                                    updated.remove("${entry.first}|${entry.second}|${entry.third}")
                                    prefs.edit().putStringSet("challenge_log", updated).apply()
                                    challengeRefresh++
                                }) { Text(if (cz) "SMAZAT" else "DELETE", color = Color(0xFFFF8B80), fontSize = 10.sp) }
                            }
                        }
                    }
                    if (challengeDialog) {
                        AlertDialog(
                            onDismissRequest = { challengeDialog = false },
                            title = { Text(if (cz) "Upravit záznam" else "Edit entry") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(if (cz) "Cvik: ${challengeLabels[challengeNames.indexOf(challengeExercise).coerceAtLeast(0)]}" else "Exercise: ${challengeLabels[challengeNames.indexOf(challengeExercise).coerceAtLeast(0)]}")
                                    OutlinedTextField(value = challengeCount, onValueChange = { challengeCount = it.filter(Char::isDigit).take(5) }, label = { Text(if (cz) "Počet opakování" else "Reps") }, singleLine = true)
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    val count = challengeCount.toIntOrNull()
                                    val old = challengeEditing
                                    if (count != null && count > 0 && old != null) {
                                        val updated = (prefs.getStringSet("challenge_log", emptySet()) ?: emptySet()).toMutableSet()
                                        updated.remove(old)
                                        val stamp = old.split("|")[0]
                                        updated.add("$stamp|$challengeExercise|$count")
                                        prefs.edit().putStringSet("challenge_log", updated).apply()
                                        challengeRefresh++
                                    }
                                    challengeDialog = false
                                }) { Text(if (cz) "ULOŽIT" else "SAVE") }
                            },
                            dismissButton = { TextButton(onClick = { challengeDialog = false }) { Text(if (cz) "ZRUŠIT" else "CANCEL") } }
                        )
                    }

                } else if (!activeWorkout && timer.stage != "DONE" && screen == "SETTINGS") {
                    TextButton(onClick = { screen = "HOME" }) { Text("‹  ${if (cz) "Zpět" else "Back"}", color = Color(0xFF9BE15D)) }
                    Text(if (cz) "Nastavení" else "Settings", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                    Text(if (cz) "Jazyk" else "Language", color = Color.LightGray)
                    Row {
                        FilterChip(selected = cz, onClick = { languageCode = "CZ"; prefs.edit().putString("language", "CZ").apply() }, label = { Text("Čeština") })
                        Spacer(Modifier.width(8.dp))
                        FilterChip(selected = !cz, onClick = { languageCode = "EN"; prefs.edit().putString("language", "EN").apply() }, label = { Text("English") })
                    }
                    Text(if (cz) "Automatická progrese" else "Automatic progression", color = Color.LightGray)
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF202A1B))) {
                        Text(if (cz) "Po každých 5 dokončených trénincích se uzavře týden. Opakování se upraví podle plánu; obtížnost zvýšíš pouze tehdy, když sám chceš. Každý 4. týden je lehčí." else "A week closes after 5 completed workouts. Reps follow the plan; increase difficulty only when you choose. Every 4th week is lighter.", color = Color(0xFFB8E88C), fontSize = 11.sp, modifier = Modifier.fillMaxWidth().padding(12.dp))
                    }
                    Text(if (cz) "Tempo opakování" else "Rep tempo", color = Color.LightGray)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { tempo = (tempo - 1).coerceAtLeast(1); prefs.edit().putInt("tempo", tempo).apply() }) { Text("−") }
                        Text("$tempo s")
                        TextButton(onClick = { tempo = (tempo + 1).coerceAtMost(4); prefs.edit().putInt("tempo", tempo).apply() }) { Text("+") }
                    }
                    Text(if (cz) "Pauza mezi sériemi" else "Rest between sets", color = Color.LightGray)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { restSeconds = (restSeconds - 5).coerceAtLeast(5); prefs.edit().putInt("rest", restSeconds).apply() }) { Text("−") }
                        Text("$restSeconds s")
                        TextButton(onClick = { restSeconds = (restSeconds + 5).coerceAtMost(180); prefs.edit().putInt("rest", restSeconds).apply() }) { Text("+") }
                    }

                } else if (!activeWorkout && timer.stage != "DONE" && screen == "STATS") {
                    TextButton(onClick = { screen = "HOME" }) { Text("‹  ${if (cz) "Zpět" else "Back"}", color = Color(0xFF9BE15D)) }
                    Text(if (cz) "Statistiky" else "Statistics", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                    Text("$completedWorkouts", color = Color(0xFF9BE15D), fontWeight = FontWeight.Black, fontSize = 48.sp)
                    Text(if (cz) "Dokončených tréninků" else "Completed workouts", color = Color.LightGray)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Card(Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222A))) { Column(Modifier.padding(12.dp)) { Text("${totalWorkoutSeconds / 3600} h ${(totalWorkoutSeconds % 3600) / 60} min", color = Color(0xFF9BE15D), fontWeight = FontWeight.Bold); Text(if (cz) "Celkový čas" else "Total time", color = Color.LightGray, fontSize = 10.sp) } }
                        Card(Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222A))) { Column(Modifier.padding(12.dp)) { Text("$weeklyDone / 5", color = Color(0xFF9BE15D), fontWeight = FontWeight.Bold); Text(if (cz) "Tréninků za 7 dní" else "Workouts in 7 days", color = Color.LightGray, fontSize = 10.sp) } }
                    }
                    val orderedSessions = sessionLog.toList().mapNotNull { entry ->
                        val parts = entry.split("|")
                        if (parts.size >= 5) {
                            val timestamp = parts[0].toLongOrNull() ?: return@mapNotNull null
                            val repsValue = parts[3].toIntOrNull() ?: return@mapNotNull null
                            timestamp to repsValue
                        } else null
                    }.sortedBy { it.first }
                    val bestReps = orderedSessions.maxOfOrNull { it.second } ?: 0
                    val recentReps = orderedSessions.takeLast(8)
                    val currentMonth = java.time.YearMonth.now()
                    val monthSessions = sessionLog.mapNotNull { entry ->
                        val parts = entry.split("|")
                        val stamp = parts.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
                        val date = java.time.Instant.ofEpochMilli(stamp).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                        if (java.time.YearMonth.from(date) == currentMonth) parts else null
                    }
                    val monthSeconds = monthSessions.sumOf { it.getOrNull(4)?.toIntOrNull() ?: 0 }
                    val effortValues = sessionLog.mapNotNull { it.split("|").getOrNull(5)?.toIntOrNull() }
                    val averageEffort = if (effortValues.isEmpty()) 0f else effortValues.average().toFloat()
                    val totalPlannedReps = sessionLog.sumOf { it.split("|").getOrNull(3)?.toIntOrNull()?.times(9) ?: 0 }
                    val totalPlannedSets = sessionLog.size * 9
                    Text(if (cz) "MĚSÍČNÍ REPORT · ${currentMonth.monthValue}/${currentMonth.year}" else "MONTHLY REPORT · ${currentMonth.monthValue}/${currentMonth.year}", color = Color(0xFF9BE15D), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Card(Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222A))) {
                            Column(Modifier.padding(11.dp)) {
                                Text("${monthSessions.size}", color = Color(0xFF9BE15D), fontWeight = FontWeight.Bold, fontSize = 22.sp)
                                Text(if (cz) "Tréninků tento měsíc" else "Workouts this month", color = Color.LightGray, fontSize = 9.sp)
                            }
                        }
                        Card(Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222A))) {
                            Column(Modifier.padding(11.dp)) {
                                Text("${monthSeconds / 3600} h ${(monthSeconds % 3600) / 60} min", color = Color(0xFF9BE15D), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                Text(if (cz) "Čas tento měsíc" else "Time this month", color = Color.LightGray, fontSize = 9.sp)
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Card(Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222A))) {
                            Column(Modifier.padding(11.dp)) {
                                Text(totalPlannedReps.toString(), color = Color(0xFF9BE15D), fontWeight = FontWeight.Bold, fontSize = 22.sp)
                                Text(if (cz) "Plánovaná opakování celkem" else "Total planned reps", color = Color.LightGray, fontSize = 9.sp)
                            }
                        }
                        Card(Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = Color(0xFF1B222A))) {
                            Column(Modifier.padding(11.dp)) {
                                Text(totalPlannedSets.toString(), color = Color(0xFF9BE15D), fontWeight = FontWeight.Bold, fontSize = 22.sp)
                                Text(if (cz) "Plánované série celkem" else "Total planned sets", color = Color.LightGray, fontSize = 9.sp)
                            }
                        }
                    }
                    Text(if (cz) "Průměrná náročnost: ${if (averageEffort == 0f) "zatím bez hodnocení" else String.format("%.1f / 5", averageEffort)}" else "Average effort: ${if (averageEffort == 0f) "not rated yet" else String.format("%.1f / 5", averageEffort)}", color = Color.LightGray, fontSize = 11.sp)
                    if (averageEffort >= 4f) {
                        Text(if (cz) "⚠️ Tréninky jsou dlouhodobě náročné. Dopřej si regeneraci a nezvyšuj zatím obtížnost." else "⚠️ Workouts have been demanding. Prioritize recovery and hold difficulty for now.", color = Color(0xFFFFC45C), fontSize = 10.sp)
                    } else if (averageEffort > 0f) {
                        Text(if (cz) "Zátěž vypadá zvládnutelně. Zvyšuj obtížnost jen při dobré technice a dostatečné regeneraci." else "Your workload looks manageable. Increase difficulty only with good form and enough recovery.", color = Color(0xFFB8E88C), fontSize = 10.sp)
                    }
                    Text(if (cz) "Aktuální úroveň: ${level.cz}" else "Current level: ${level.en}", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text(if (cz) "Týden $trainingWeek · cíl $reps opakování" else "Week $trainingWeek · target $reps reps", color = Color.LightGray, fontSize = 12.sp)
                    LinearProgressIndicator(progress = { (completedWorkouts % 5) / 5f }, modifier = Modifier.fillMaxWidth().height(8.dp), color = Color(0xFF9BE15D), trackColor = Color(0xFF35404A))
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171D22)), shape = RoundedCornerShape(15.dp)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Text(if (cz) "VÝVOJ VÝKONU" else "PERFORMANCE PROGRESS", color = Color(0xFF9BE15D), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column {
                                    Text("$bestReps", color = Color(0xFF9BE15D), fontWeight = FontWeight.Black, fontSize = 25.sp)
                                    Text(if (cz) "Nejvíce opakování v plánu" else "Highest planned reps", color = Color.LightGray, fontSize = 9.sp)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text("${recentReps.lastOrNull()?.second ?: 0}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                                    Text(if (cz) "Poslední trénink" else "Latest workout", color = Color.LightGray, fontSize = 9.sp)
                                }
                            }
                            Row(Modifier.fillMaxWidth().height(100.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                                val chartMax = (recentReps.maxOfOrNull { it.second } ?: 1).coerceAtLeast(1)
                                recentReps.forEach { point ->
                                    Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                                        Text("${point.second}", color = Color.LightGray, fontSize = 8.sp)
                                        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.BottomCenter) {
                                            Box(Modifier.fillMaxWidth(0.72f).fillMaxHeight((point.second.toFloat() / chartMax).coerceIn(0.08f, 1f)).background(Color(0xFF9BE15D), RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp)))
                                        }
                                    }
                                }
                            }
                            Text(if (cz) "Graf ukazuje předepsaná opakování v posledních trénincích." else "Chart shows planned reps in your latest workouts.", color = Color.LightGray, fontSize = 9.sp)
                        }
                    }
                    Text(if (cz) "Osobní rekordy a cíle" else "Personal records & goals", color = Color.White, fontWeight = FontWeight.Bold)
                    listOf(5, 10, 25, 50, 100).forEach { goal ->
                        val unlocked = completedWorkouts >= goal
                        Row(Modifier.fillMaxWidth().background(Color(0xFF1B222A), RoundedCornerShape(10.dp)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (unlocked) "🏅" else "🔒", fontSize = 17.sp)
                            Text(if (cz) "$goal dokončených tréninků" else "$goal completed workouts", color = if (unlocked) Color(0xFFB8E88C) else Color.LightGray, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            if (unlocked) Text("✓", color = Color(0xFF9BE15D), fontWeight = FontWeight.Bold)
                        }
                    }
                    Text(if (cz) "Poslední tréninky" else "Recent workouts", color = Color.White, fontWeight = FontWeight.Bold)
                    sessionLog.toList().sortedDescending().take(8).forEach { entry ->
                        val parts = entry.split("|")
                        if (parts.size >= 5) {
                            val routineTitle = routines.getOrNull(parts[1].toIntOrNull() ?: 0)?.let { if (cz) it.cz else it.en } ?: "Workout"
                            Text("$routineTitle · ${parts[3]} reps · ${formatTime(parts[4].toIntOrNull() ?: 0)}", color = Color.LightGray, fontSize = 11.sp)
                        }
                    }
                    Text(if (completedWorkouts >= 10) (if (cz) "🏆 Odznak: Pokročilý" else "🏆 Achievement: Advanced") else if (completedWorkouts >= 5) (if (cz) "🏅 Odznak: Středně pokročilý" else "🏅 Achievement: Intermediate") else (if (cz) "🎯 První cíl: dokonči 5 tréninků" else "🎯 First goal: complete 5 workouts"), color = Color(0xFFB8E88C), fontWeight = FontWeight.Bold)

                } else if (!activeWorkout && timer.stage != "DONE" && screen == "INFO") {
                    TextButton(onClick = { screen = "HOME" }) { Text("‹  ${if (cz) "Zpět" else "Back"}", color = Color(0xFF9BE15D)) }
                    Text("FIT PROGRESSION", color = Color(0xFF9BE15D), fontWeight = FontWeight.Black, fontSize = 22.sp)
                    Text(if (cz) "Trénink, který tě posouvá dál. Vyber program, úroveň a postupuj krok za krokem." else "Training that moves you forward. Choose a program, select your level and progress step by step.", color = Color.LightGray)

                } else if (timer.stage == "DONE") {
                    Spacer(Modifier.weight(1f))
                    Text("✓", color = MaterialTheme.colorScheme.primary, fontSize = 64.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                    Text(if (cz) "TRÉNINK DOKONČEN!" else "WORKOUT COMPLETE!", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally))
                    Text("${if (cz) "Celkový čas" else "Total time"}: ${formatTime(timer.totalSeconds)}", color = Color.LightGray, modifier = Modifier.align(Alignment.CenterHorizontally))
                    Text(if (cz) "Jak náročný byl dnešní trénink?" else "How hard was this workout?", color = Color.LightGray, fontSize = 12.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (1..5).forEach { rating ->
                            FilterChip(
                                selected = effortRating == rating,
                                onClick = { effortRating = rating },
                                modifier = Modifier.weight(1f),
                                label = { Text("$rating", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) }
                            )
                        }
                    }
                    Text(if (cz) "1 = lehký · 5 = velmi náročný" else "1 = easy · 5 = very hard", color = Color.Gray, fontSize = 9.sp)
                    Button(onClick = {
                        completedWorkouts++
                        val dateSet = (prefs.getStringSet("workout_dates", emptySet()) ?: emptySet()).toMutableSet()
                        dateSet.add(java.time.LocalDate.now().toString())
                        val log = (prefs.getStringSet("session_log", emptySet()) ?: emptySet()).toMutableSet()
                        log.add("${System.currentTimeMillis()}|$routineIndex|${level.name}|$reps|${timer.totalSeconds}|$effortRating")
                        val secondsTotal = prefs.getInt("total_seconds", 0) + timer.totalSeconds
                        prefs.edit().putInt("completed", completedWorkouts).putStringSet("workout_dates", dateSet).putStringSet("session_log", log).putInt("total_seconds", secondsTotal).apply()
                        val finishedWeek = completedWorkouts % 5 == 0
                        context.startService(Intent(context, WorkoutTimerService::class.java).setAction(WorkoutTimerService.ACTION_STOP))
                        screen = "HOME"
                        if (finishedWeek) showWeekReview = true
                    }, modifier = Modifier.fillMaxWidth()) { Text(if (cz) "ULOŽIT A ZPĚT" else "SAVE & HOME") }
                    Spacer(Modifier.weight(1f))
                } else {
                    val isRest = timer.stage == "REST"
                    val title = if (cz) currentExercise.cz else currentExercise.en
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(if (cz) "CVIK ${currentExerciseIndex + 1}/3" else "EXERCISE ${currentExerciseIndex + 1}/3", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        Text("${if (cz) "CELKEM" else "TOTAL"} ${formatTime(timer.totalSeconds)}", color = Color.LightGray, fontSize = 12.sp)
                    }
                    Card(Modifier.weight(1f).fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(24.dp)) {
                        Column(Modifier.fillMaxSize().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(if (isRest) (if (cz) "ODPOČINEK" else "REST") else title.uppercase(), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (isRest) Color(0xFFFFC45C) else Color.White)
                            if (!isRest) {
                                Image(painterResource(currentExercise.image), contentDescription = title, modifier = Modifier.fillMaxWidth().weight(1f), contentScale = ContentScale.Fit)
                                Text(title, fontSize = 21.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                                Text("${reps} ${if (cz) "opakování" else "reps"} · ${tempo} s / ${if (cz) "opakování" else "rep"}", color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
                            } else {
                                Spacer(Modifier.weight(1f))
                                Text(if (cz) "Připrav se na další sérii" else "Get ready for the next set", color = Color.LightGray)
                                Spacer(Modifier.weight(1f))
                            }
                            Text(formatTime(timer.secondsLeft), fontSize = 54.sp, fontWeight = FontWeight.Bold, color = if (isRest) Color(0xFFFFC45C) else MaterialTheme.colorScheme.primary)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                (0..2).forEach { index ->
                                    val isCurrent = !isRest && timer.setIndex == index
                                    val isPast = index < timer.setIndex || (isRest && index <= timer.setIndex)
                                    Box(
                                        Modifier.weight(1f).height(42.dp)
                                            .background(
                                                when { isCurrent -> MaterialTheme.colorScheme.primary; isPast -> Color(0xFF35523A); else -> Color(0xFF344252) },
                                                RoundedCornerShape(10.dp)
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("${if (cz) "SÉRIE" else "SET"} ${index + 1}", color = if (isCurrent) Color.Black else Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                    }
                                }
                            }
                            Text(if (cz) "Celkový čas se měří automaticky." else "Total workout time is tracked automatically.", color = Color.Gray, fontSize = 11.sp)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { context.startService(Intent(context, WorkoutTimerService::class.java).setAction(if (timer.paused) WorkoutTimerService.ACTION_RESUME else WorkoutTimerService.ACTION_PAUSE)) },
                            modifier = Modifier.weight(1f)
                        ) { Text(if (timer.paused) (if (cz) "POKRAČOVAT" else "RESUME") else (if (cz) "PAUZA" else "PAUSE")) }
                        OutlinedButton(
                            onClick = { context.startService(Intent(context, WorkoutTimerService::class.java).setAction(WorkoutTimerService.ACTION_STOP)); screen = "HOME" },
                            modifier = Modifier.weight(1f)
                        ) { Text(if (cz) "UKONČIT" else "STOP") }
                    }
                }
            }
            if (showWeekReview) {
                val nextLevel = when (level) {
                    Level.BEGINNER -> Level.INTERMEDIATE
                    Level.INTERMEDIATE -> Level.ADVANCED
                    Level.ADVANCED -> Level.ADVANCED
                }
                AlertDialog(
                    onDismissRequest = { showWeekReview = false },
                    containerColor = Color(0xFF1B2430),
                    title = { Text(if (cz) "TÝDEN DOKONČEN! 🏆" else "WEEK COMPLETE! 🏆", color = Color(0xFF9BE15D), fontWeight = FontWeight.Bold) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(if (cz) "Dokončil jsi 5 tréninků. Skvělá práce!" else "You completed 5 workouts. Great work!", color = Color.White)
                            Text(if (cz) "Chceš pokračovat na stejné úrovni (" + level.cz + "), nebo přejít na " + nextLevel.cz + "?" else "Keep the same level (" + level.en + ") or move to " + nextLevel.en + "?", color = Color.LightGray)
                            Text(if (cz) "Opakování pro další týden se upraví podle plánu. Můžeš také kdykoliv zvolit jiný program." else "Reps for the next week follow your plan. You can also choose another program anytime.", color = Color(0xFFB8E88C), fontSize = 12.sp)
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            levelName = nextLevel.name
                            prefs.edit().putString("level", nextLevel.name).apply()
                            showWeekReview = false
                        }) { Text(if (cz) "ZVÝŠIT ÚROVEŇ" else "LEVEL UP", color = Color(0xFF9BE15D), fontWeight = FontWeight.Bold) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showWeekReview = false }) { Text(if (cz) "POKRAČOVAT STEJNĚ" else "KEEP CURRENT LEVEL", color = Color.White) }
                    }
                )
            }
        }
    }
}
