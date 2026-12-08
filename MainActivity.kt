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
import java.util.Calendar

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
    val level = Level.valueOf(levelName)
    var routineIndex by rememberSaveable { mutableIntStateOf(prefs.getInt("routine", 0).coerceIn(0, 4)) }
    var tempo by rememberSaveable { mutableIntStateOf(prefs.getInt("tempo", 2).coerceIn(1, 4)) }
    var restSeconds by rememberSaveable { mutableIntStateOf(prefs.getInt("rest", 30).coerceIn(5, 180)) }
    var screen by rememberSaveable { mutableStateOf("HOME") }
    var selectedExerciseIndex by rememberSaveable { mutableIntStateOf(0) }
    var completedWorkouts by rememberSaveable { mutableIntStateOf(prefs.getInt("completed", 0)) }
    val thisWeekKey = remember {
        val calendar = Calendar.getInstance()
        "%04d-%02d".format(calendar.get(Calendar.YEAR), calendar.get(Calendar.WEEK_OF_YEAR))
    }
    val weekDoneCount = (0..4).count { prefs.getBoolean("done_${thisWeekKey}_$it", false) }
    val dayRepOffsets = listOf(0, 1, 2, 1, 2)

    val routines = remember {
        listOf(
            Routine("Základní fitness", "Basic Fitness", listOf(
                Exercise(R.drawable.exercise_squat, "Dřep", "Squat"),
                Exercise(R.drawable.exercise_pushup, "Klik", "Push-up"),
                Exercise(R.drawable.exercise_kb_deadlift, "Mrtvý tah s kettlebellem", "Kettlebell Deadlift")
            )),
            Routine("Nohy, prsa a záda", "Legs, Chest & Back", listOf(
                Exercise(R.drawable.exercise_goblet_squat, "Goblet dřep", "Goblet Squat"),
                Exercise(R.drawable.exercise_incline_pushup, "Klik o vyvýšenou oporu", "Incline Push-up"),
                Exercise(R.drawable.exercise_band_row, "Přítahy gumy", "Resistance Band Row")
            )),
            Routine("Síla horní části těla", "Upper Body Strength", listOf(
                Exercise(R.drawable.exercise_reverse_lunge, "Výpad vzad", "Reverse Lunge"),
                Exercise(R.drawable.exercise_floor_press, "Tlak vleže s kettlebellem", "Kettlebell Floor Press"),
                Exercise(R.drawable.exercise_band_pull_apart, "Rozpažování s gumou", "Band Pull-apart")
            )),
            Routine("Záda a střed těla", "Back & Core", listOf(
                Exercise(R.drawable.exercise_squat, "Dřep", "Squat"),
                Exercise(R.drawable.exercise_kb_row, "Přítah kettlebellu", "Kettlebell Row"),
                Exercise(R.drawable.exercise_bird_dog, "Bird dog", "Bird Dog")
            )),
            Routine("Funkční celé tělo", "Functional Full Body", listOf(
                Exercise(R.drawable.exercise_glute_bridge, "Most", "Glute Bridge"),
                Exercise(R.drawable.exercise_band_press, "Tlaky gumy nad hlavu", "Band Overhead Press"),
                Exercise(R.drawable.exercise_farmers_carry, "Farmářská chůze", "Farmer's Carry")
            ))
        )
    }

    val routine = routines[routineIndex]
    val currentExerciseIndex = timer.exerciseIndex.coerceIn(0, 2)
    val currentExercise = routine.exercises[currentExerciseIndex]
    val progressionWeek = prefs.getInt("progress_week_${level.name}", 0).coerceAtLeast(0)
    val reps = (level.base + progressionWeek + dayRepOffsets[routineIndex]).coerceAtMost(30)
    val routineDoneThisWeek = prefs.getBoolean("done_${thisWeekKey}_$routineIndex", false)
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
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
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
                        Text(if (cz) "TÝDENNÍ PLÁN" else "WEEKLY PLAN", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("$weekDoneCount/5", color = Color(0xFF9BE15D), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    Text(
                        if (cz) "Vyber si trénink od jednoduššího po náročnější. Víkend necháváme na regeneraci." else "Choose a workout from easier to harder. Weekends are reserved for recovery.",
                        color = Color.LightGray, fontSize = 10.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Level.entries.forEach { item ->
                            FilterChip(
                                selected = level == item,
                                onClick = { levelName = item.name; prefs.edit().putString("level", item.name).apply() },
                                label = { Text(if (cz) item.cz else item.en, fontSize = 10.sp) }
                            )
                        }
                    }
                    routines.forEachIndexed { index, item ->
                        val done = prefs.getBoolean("done_${thisWeekKey}_$index", false)
                        val itemReps = (level.base + progressionWeek + dayRepOffsets[index]).coerceAtMost(30)
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable {
                                routineIndex = index
                                prefs.edit().putInt("routine", index).apply()
                                screen = "PROGRAM"
                            },
                            colors = CardDefaults.cardColors(containerColor = if (index == routineIndex) Color(0xFF202A1B) else Color(0xFF171D22)),
                            shape = RoundedCornerShape(15.dp),
                            border = if (index == routineIndex) androidx.compose.foundation.BorderStroke(1.5.dp, Color(0xFF9BE15D)) else null
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Image(
                                    painter = painterResource(item.exercises.first().image),
                                    contentDescription = null,
                                    modifier = Modifier.size(58.dp).background(Color(0xFF10151D), RoundedCornerShape(10.dp)),
                                    contentScale = ContentScale.Crop
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        "${if (cz) "DEN" else "DAY"} ${index + 1} · ${if (cz) item.cz else item.en}",
                                        color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp
                                    )
                                    Text(
                                        "3 ${if (cz) "cviky" else "exercises"} · 3 ${if (cz) "série" else "sets"} · $itemReps ${if (cz) "opak." else "reps"}",
                                        color = Color.LightGray, fontSize = 10.sp
                                    )
                                    Text(
                                        if (done) (if (cz) "✓ SPLNĚNO TENTO TÝDEN" else "✓ COMPLETED THIS WEEK") else (if (cz) "Připraveno ke cvičení" else "Ready to start"),
                                        color = if (done) Color(0xFF9BE15D) else Color.Gray, fontSize = 9.sp, fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Text(if (done) "✓" else "›", color = if (done) Color(0xFF9BE15D) else Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF202A1B)),
                        shape = RoundedCornerShape(13.dp)
                    ) {
                        Text(
                            if (cz) "DEN 6–7 · REGENERACE A ODPOČINEK" else "DAY 6–7 · RECOVERY AND REST",
                            color = Color(0xFFB8E88C), fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp)
                        )
                        Text(
                            if (cz) "PROGRESE: Den 1 začíná na ${level.base} opakováních. Další dny postupně přidávají opakování. Po dokončení všech 5 tréninků se další týden obtížnost zvýší." else "PROGRESSION: Day 1 starts at ${level.base} reps. Reps increase across the week. Complete all 5 workouts to increase next week's difficulty.",
                            color = Color(0xFFB8E88C), fontSize = 10.sp, modifier = Modifier.fillMaxWidth().padding(12.dp)
                        )
                    }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF171D22)),
                        shape = RoundedCornerShape(15.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("🏆", fontSize = 27.sp)
                            Column(Modifier.weight(1f)) {
                                Text(if (cz) "Tvůj pokrok" else "Your progress", color = Color(0xFF9BE15D), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text(
                                    if (cz) "$completedWorkouts tréninků · ${completedWorkouts * 15} min" else "$completedWorkouts workouts · ${completedWorkouts * 15} min",
                                    color = Color.LightGray,
                                    fontSize = 10.sp
                                )
                            }
                            Text("▰▰▰", color = Color(0xFF9BE15D), fontSize = 17.sp)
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
                                painter = painterResource(routine.exercises.first().image),
                                contentDescription = null,
                                modifier = Modifier.size(66.dp).background(Color(0xFF10151D), RoundedCornerShape(12.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Column {
                                Text(if (cz) routine.cz else routine.en, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text(
                                    if (cz) "3 cviky · 3 série · $reps opakování" else "3 exercises · 3 sets · $reps reps",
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
                                        "${reps} ${if (cz) "opakování" else "reps"}",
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

                } else if (!activeWorkout && timer.stage != "DONE" && screen == "SETTINGS") {
                    TextButton(onClick = { screen = "HOME" }) { Text("‹  ${if (cz) "Zpět" else "Back"}", color = Color(0xFF9BE15D)) }
                    Text(if (cz) "Nastavení" else "Settings", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                    Text(if (cz) "Jazyk" else "Language", color = Color.LightGray)
                    Row {
                        FilterChip(selected = cz, onClick = { languageCode = "CZ"; prefs.edit().putString("language", "CZ").apply() }, label = { Text("Čeština") })
                        Spacer(Modifier.width(8.dp))
                        FilterChip(selected = !cz, onClick = { languageCode = "EN"; prefs.edit().putString("language", "EN").apply() }, label = { Text("English") })
                    }
                    Text(if (cz) "Úroveň obtížnosti" else "Difficulty", color = Color.LightGray)
                    Level.entries.forEach { item ->
                        FilterChip(
                            selected = level == item,
                            onClick = { levelName = item.name; prefs.edit().putString("level", item.name).apply() },
                            label = { Text(if (cz) item.cz else item.en) }
                        )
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

                } else if (!activeWorkout && timer.stage != "DONE" && screen == "INFO") {
                    TextButton(onClick = { screen = "HOME" }) { Text("‹  ${if (cz) "Zpět" else "Back"}", color = Color(0xFF9BE15D)) }
                    Text("FIT PROGRESSION", color = Color(0xFF9BE15D), fontWeight = FontWeight.Black, fontSize = 22.sp)
                    Text(if (cz) "Trénink, který tě posouvá dál. Vyber program, úroveň a postupuj krok za krokem." else "Training that moves you forward. Choose a program, select your level and progress step by step.", color = Color.LightGray)

                } else if (timer.stage == "DONE") {
                    Spacer(Modifier.weight(1f))
                    Text("✓", color = MaterialTheme.colorScheme.primary, fontSize = 64.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                    Text(if (cz) "TRÉNINK DOKONČEN!" else "WORKOUT COMPLETE!", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally))
                    Text("${if (cz) "Celkový čas" else "Total time"}: ${formatTime(timer.totalSeconds)}", color = Color.LightGray, modifier = Modifier.align(Alignment.CenterHorizontally))
                    Button(onClick = {
                        if (!prefs.getBoolean("done_${thisWeekKey}_$routineIndex", false)) {
                            prefs.edit()
                                .putBoolean("done_${thisWeekKey}_$routineIndex", true)
                                .putInt("completed", completedWorkouts + 1)
                                .apply()
                            completedWorkouts++
                            val allFiveDone = (0..4).all { index ->
                                index == routineIndex || prefs.getBoolean("done_${thisWeekKey}_$index", false)
                            }
                            if (allFiveDone) {
                                val nextProgress = prefs.getInt("progress_week_${level.name}", 0) + 1
                                prefs.edit().putInt("progress_week_${level.name}", nextProgress).apply()
                            }
                        }
                        context.startService(Intent(context, WorkoutTimerService::class.java).setAction(WorkoutTimerService.ACTION_STOP))
                        screen = "HOME"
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
        }
    }
}
