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
import androidx.compose.foundation.layout.*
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
    val level = Level.valueOf(levelName)
    var routineIndex by rememberSaveable { mutableIntStateOf(prefs.getInt("routine", 0).coerceIn(0, 4)) }
    var tempo by rememberSaveable { mutableIntStateOf(prefs.getInt("tempo", 2).coerceIn(1, 4)) }
    var restSeconds by rememberSaveable { mutableIntStateOf(prefs.getInt("rest", 30).coerceIn(5, 180)) }
    var screen by rememberSaveable { mutableStateOf("HOME") }
    var completedWorkouts by rememberSaveable { mutableIntStateOf(prefs.getInt("completed", 0)) }

    val routines = remember {
        listOf(
            Routine("Základní celé tělo", "Full Body Basics", listOf(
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
    val reps = level.base + (prefs.getInt("progress_${level.name}_${routineIndex}", 0)).coerceAtLeast(0)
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
                Modifier.fillMaxSize().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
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

                if (!activeWorkout && timer.stage != "DONE") {
                    Text(if (cz) "ÚROVEŇ" else "LEVEL", color = Color.LightGray, fontSize = 12.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Level.entries.forEach { item ->
                            FilterChip(
                                selected = level == item,
                                onClick = { levelName = item.name; prefs.edit().putString("level", item.name).apply() },
                                label = { Text(if (cz) item.cz else item.en, fontSize = 10.sp) }
                            )
                        }
                    }
                    Text(if (cz) "PROGRAM" else "PROGRAM", color = Color.LightGray, fontSize = 12.sp)
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        routines.forEachIndexed { index, item ->
                            FilterChip(
                                selected = routineIndex == index,
                                onClick = { routineIndex = index; prefs.edit().putInt("routine", index).apply() },
                                label = { Text("${index + 1}. ${if (cz) item.cz else item.en}", fontSize = 12.sp) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(if (cz) "NASTAVENÍ ČASOVAČE" else "TIMER SETTINGS", fontWeight = FontWeight.Bold)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(if (cz) "Tempo opakování" else "Rep tempo")
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { tempo = (tempo - 1).coerceAtLeast(1); prefs.edit().putInt("tempo", tempo).apply() }) { Text("−") }
                                    Text("$tempo s", fontWeight = FontWeight.Bold)
                                    TextButton(onClick = { tempo = (tempo + 1).coerceAtMost(4); prefs.edit().putInt("tempo", tempo).apply() }) { Text("+") }
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(if (cz) "Pauza" else "Rest")
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { restSeconds = (restSeconds - 5).coerceAtLeast(5); prefs.edit().putInt("rest", restSeconds).apply() }) { Text("−") }
                                    Text("$restSeconds s", fontWeight = FontWeight.Bold)
                                    TextButton(onClick = { restSeconds = (restSeconds + 5).coerceAtMost(180); prefs.edit().putInt("rest", restSeconds).apply() }) { Text("+") }
                                }
                            }
                            Text(if (cz) "3 cviky · 3 série · ${level.base} opakování na sérii" else "3 exercises · 3 sets · ${level.base} reps per set", color = Color.LightGray, fontSize = 12.sp)
                        }
                    }
                    Spacer(Modifier.weight(1f))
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
                        modifier = Modifier.fillMaxWidth().height(56.dp)
                    ) { Text(if (cz) "START TRÉNINKU" else "START WORKOUT", fontWeight = FontWeight.Bold) }
                    Text("${completedWorkouts} ${if (cz) "dokončených tréninků" else "workouts completed"}", color = Color.Gray, fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                } else if (timer.stage == "DONE") {
                    Spacer(Modifier.weight(1f))
                    Text("✓", color = MaterialTheme.colorScheme.primary, fontSize = 64.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                    Text(if (cz) "TRÉNINK DOKONČEN!" else "WORKOUT COMPLETE!", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally))
                    Text("${if (cz) "Celkový čas" else "Total time"}: ${formatTime(timer.totalSeconds)}", color = Color.LightGray, modifier = Modifier.align(Alignment.CenterHorizontally))
                    Button(onClick = {
                        completedWorkouts++
                        prefs.edit().putInt("completed", completedWorkouts).apply()
                        val key = "progress_${level.name}_${routineIndex}"
                        prefs.edit().putInt(key, prefs.getInt(key, 0) + 1).apply()
                        context.startService(Intent(context, WorkoutTimerService::class.java).setAction(WorkoutTimerService.ACTION_STOP))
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
