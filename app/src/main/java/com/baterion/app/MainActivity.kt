package com.baterion.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.baterion.app.data.AlertNotifier
import com.baterion.app.data.AppActions
import com.baterion.app.service.MonitorService
import com.baterion.app.work.UpdateWorker
import com.baterion.app.ui.components.LocalCardHazeState
import com.baterion.app.ui.components.LocalPagerScrollLock
import com.baterion.app.ui.components.LogoMark
import com.baterion.app.ui.components.ProgressBar
import com.baterion.app.ui.components.UPDATE_CHANGES_MAX_HEIGHT_DP
import com.baterion.app.ui.components.UpdateChanges
import com.baterion.app.ui.screens.AjustesScreen
import com.baterion.app.ui.screens.CargandoScreen
import com.baterion.app.ui.screens.DrenajeScreen
import com.baterion.app.ui.screens.ModsScreen
import com.baterion.app.ui.screens.SaludScreen
import com.baterion.app.ui.screens.TutorialScreen
import com.baterion.app.ui.screens.UsoScreen
import com.baterion.app.ui.theme.AmoledPalette
import com.baterion.app.ui.theme.BaterionTheme
import com.baterion.app.ui.theme.BlancoPalette
import com.baterion.app.ui.theme.GrisFrioPalette
import com.baterion.app.ui.theme.LiquidGlassPalette
import com.baterion.app.ui.theme.LocalPalette
import com.baterion.app.ui.theme.ThemeMode
import com.baterion.app.viewmodel.MainViewModel
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    /** Sube al tocar la notificación de actualización: la raíz lo escucha
     *  para mostrar el aviso aunque antes se hubiera descartado. */
    private val openUpdateSignal =
        androidx.compose.runtime.mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        MonitorService.startIfEnabled(this)
        // Mods 2.5.0 al abrir: si el monitor murió con algo aplicado,
        // reconcile restaura o reaplica según lo guardado.
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            // 2.7.4 al abrir/actualizar: por debajo del umbral manual
            // el bypass queda apagado y carga normal; el umbral no
            // se cambia solo.
            runCatching {
                com.baterion.app.data.Repository(this@MainActivity)
                    .reconcilePassThrough()
            }
            runCatching {
                com.baterion.app.data.Mods250.reconcile(
                    this@MainActivity,
                    com.baterion.app.data.Mods250.Trigger.APERTURA
                ).forEach {
                    com.baterion.app.data.AlertNotifier.show(this@MainActivity, it)
                }
            }
        }
        if (intent?.getBooleanExtra(AlertNotifier.EXTRA_OPEN_UPDATE, false) == true) {
            openUpdateSignal.intValue++
        }
        handleShortcut(intent)
        setContent { BaterionRoot(openUpdateSignal.intValue) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(AlertNotifier.EXTRA_OPEN_UPDATE, false)) {
            openUpdateSignal.intValue++
        }
        handleShortcut(intent)
    }

    /** Atajos (2.4.0) y Rutinas: extras action=limit_on/pass_on/voice_night. */
    private fun handleShortcut(intent: Intent?) {
        val action = intent?.getStringExtra("action") ?: return
        val repo = com.baterion.app.data.Repository(this)
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            when (action) {
                "limit_on" -> {
                    repo.prefsStore.update { it.copy(chargeLimitOn = true) }
                    repo.ensureChargeLimit()
                }
                "pass_on" -> {
                    val prefs = repo.prefsStore.prefs.first()
                    // Umbral manual tal cual, sin igualarlo (2.7.4).
                    val passThr = com.baterion.app.domain.Calc
                        .effectivePassThroughPct(
                            prefs.passThroughPct, prefs.chargeLimitOn,
                            prefs.chargeLimitPct
                        )
                    repo.prefsStore.update {
                        it.copy(passThroughOn = true, passThroughPct = passThr)
                    }
                    // Por debajo del umbral manual queda apagado y
                    // carga normal; solo se activa al llegar.
                    repo.reconcilePassThrough()
                }
                "voice_night" -> {
                    val night = repo.nightReports().first().firstOrNull()
                    val text = if (night == null) {
                        "Todavía no hay una noche medida en Baterion."
                    } else {
                        "Anoche bajó de ${night.fromLevel} a ${night.toLevel} por ciento, " +
                            "${com.baterion.app.domain.Calc.fmt1(night.perHour)} por ciento por hora."
                    }
                    runOnUiThread { speak(text) }
                }
            }
        }
    }

    private var tts: android.speech.tts.TextToSpeech? = null
    private fun speak(text: String) {
        tts?.shutdown()
        tts = android.speech.tts.TextToSpeech(this) { status ->
            if (status == android.speech.tts.TextToSpeech.SUCCESS) {
                tts?.language = java.util.Locale("es")
                tts?.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "baterion")
            }
        }
    }

    override fun onResume() {
        super.onResume()
        BaterionApp.isForeground = true
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching {
                com.baterion.app.data.Mods250.reconcile(
                    this@MainActivity,
                    com.baterion.app.data.Mods250.Trigger.APERTURA
                )
            }
        }
    }

    override fun onStop() {
        // Red de seguridad (2.1.4): la bandera de primer plano nunca debe
        // quedarse pegada en true bloqueando la notificación fuera.
        BaterionApp.isForeground = false
        super.onStop()
    }

    override fun onPause() {
        BaterionApp.isForeground = false
        // Si vio el aviso dentro y sale sin actualizar ni «Ahora no»,
        // que le llegue la notificación fuera (2.1.1).
        UpdateWorker.scheduleAfterExit(this)
        super.onPause()
    }
}

private data class Tab(val label: String, val icon: ImageVector)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BaterionRoot(openUpdateSignal: Int = 0, vm: MainViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val palette = when (state.prefs.themeMode) {
        ThemeMode.SISTEMA -> if (systemDark) GrisFrioPalette else BlancoPalette
        ThemeMode.BLANCO -> BlancoPalette
        ThemeMode.GRIS_FRIO -> GrisFrioPalette
        ThemeMode.LIQUID_GLASS -> LiquidGlassPalette
        ThemeMode.AMOLED -> AmoledPalette
    }

    LaunchedEffect(Unit) {
        vm.loadUnused(7)
        while (true) {
            vm.refresh()
            delay(2000)
        }
    }

    BaterionTheme(palette) {
        val p = LocalPalette.current
        var tab by rememberSaveable { mutableIntStateOf(0) }
        var showMods by rememberSaveable { mutableStateOf(false) }
        var showTutorial by rememberSaveable { mutableStateOf(false) }
        var tutorialAutoShown by rememberSaveable { mutableStateOf(false) }
        // Tutorial 2.6.3: solo primera instalación, nunca al
        // actualizar. Se decide con las preferencias ya cargadas;
        // antes se miraba el estado inicial (flag 0) y salía siempre.
        LaunchedEffect(state.prefsLoaded, state.prefs.tutorialSeenVersion) {
            if (!tutorialAutoShown &&
                com.baterion.app.domain.TutorialGate.shouldAutoShow(
                    prefsLoaded = state.prefsLoaded,
                    tutorialSeenVersion = state.prefs.tutorialSeenVersion,
                    freshInstall = vm.isFreshInstall()
                )
            ) {
                tutorialAutoShown = true
                showTutorial = true
                vm.markTutorialSeen()
            }
        }
        var dismissedUpdate by rememberSaveable { mutableIntStateOf(0) }
        // Desde la notificación de actualización: mostrar el aviso sí o sí.
        LaunchedEffect(openUpdateSignal) {
            if (openUpdateSignal > 0) {
                dismissedUpdate = 0
                vm.checkUpdate(manual = false)
            }
        }
        val tabs = listOf(
            Tab("Salud", Icons.Filled.Favorite),
            Tab("Cargando", Icons.Filled.Bolt),
            Tab("Drenaje", Icons.Filled.TrendingDown),
            Tab("Uso", Icons.Filled.Schedule),
            Tab("Ajustes", Icons.Filled.Settings)
        )
        // Deslizar izquierda/derecha entre las 5 pestañas (2.7.4):
        // HorizontalPager sincronizado con el menú flotante (tocar el
        // menú mueve la página; deslizar actualiza el menú). El
        // scroll vertical, las pestañas internas (tocar) y los
        // sliders horizontales siguen funcionando: el gesto del
        // slider, como hijo, gana sobre el del pager. En Mods (muchos
        // sliders) el deslizar se desactiva y manda el menú.
        val pagerState = rememberPagerState(initialPage = tab) { tabs.size }
        val pagerScope = rememberCoroutineScope()
        LaunchedEffect(pagerState.currentPage) {
            tab = pagerState.currentPage
            if (pagerState.currentPage != 4) showMods = false
        }
        var pagerLockedBySlider by remember { mutableStateOf(false) }
        fun goTab(index: Int) {
            if (index != 4) showMods = false
            pagerScope.launch { pagerState.animateScrollToPage(index) }
        }
        val hazeState = remember { HazeState() }
        val cardHazeState = remember { HazeState() }
        Box(Modifier.fillMaxSize().background(p.background)) {
            // Resplandor Liquid Glass: naranja profundo suave en las esquinas,
            // sobre base neutra casi negra. Sin morado y sin amarillo.
            if (p.glass) {
              Box(Modifier.fillMaxSize().hazeSource(state = cardHazeState)) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .size(420.dp)
                        .background(
                            Brush.radialGradient(
                                listOf(
                                    Color(0xFF7A2E0E).copy(alpha = 0.50f),
                                    Color.Transparent
                                )
                            )
                        )
                )
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .size(460.dp)
                        .background(
                            Brush.radialGradient(
                                listOf(
                                    Color(0xFF5C2408).copy(alpha = 0.42f),
                                    Color.Transparent
                                )
                            )
                        )
                )
              }
            }
            // Contenido con insets: nada se monta sobre la barra de estado.
            // Es la fuente del blur del menú (Haze): lo que pasa por detrás
            // del menú al desplazar se ve desenfocado a través de él.
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .hazeSource(state = hazeState)
            ) {
                // Appbar como la vista previa: logo 40, marca y modelo.
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LogoMark(40.dp)
                    Spacer(Modifier.size(11.dp))
                    Column {
                        Text(
                            "Baterion", color = p.text, fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold, lineHeight = 22.sp
                        )
                        Text(
                            state.phone?.let { "${it.name} · Android ${it.androidVersion}" }
                                ?: "Salud real de tu batería",
                            color = p.textSecondary, fontSize = 12.5.sp,
                            lineHeight = 16.sp
                        )
                    }
                }
                // Deslizar hacia abajo para actualizar en las 5 pestañas:
                // refresca los datos reales y comprueba si hay versión nueva
                // sin cerrar la app; si la hay, sale el aviso de abajo.
                var pullRefreshing by remember { mutableStateOf(false) }
                val pullScope = rememberCoroutineScope()
                val pullState = rememberPullToRefreshState()
                PullToRefreshBox(
                    isRefreshing = pullRefreshing,
                    onRefresh = {
                        pullScope.launch {
                            pullRefreshing = true
                            dismissedUpdate = 0
                            vm.refresh()
                            vm.loadUnused(7)
                            vm.checkUpdate(manual = false)
                            // Indicador visible hasta que la comprobación
                            // termine (mínimo un instante para que se vea).
                            delay(700)
                            while (vm.state.value.checkingUpdate) delay(150)
                            pullRefreshing = false
                        }
                    },
                    state = pullState,
                    modifier = Modifier.fillMaxSize(),
                    indicator = {
                        PullToRefreshDefaults.Indicator(
                            state = pullState,
                            isRefreshing = pullRefreshing,
                            modifier = Modifier.align(Alignment.TopCenter),
                            color = p.primary,
                            containerColor = p.surfaceAlt
                        )
                    }
                ) {
                  androidx.compose.runtime.CompositionLocalProvider(
                    LocalCardHazeState provides if (p.glass) cardHazeState else null,
                    LocalPagerScrollLock provides { locked: Boolean ->
                        pagerLockedBySlider = locked
                    }
                  ) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        userScrollEnabled = !showMods && !showTutorial &&
                            !pagerLockedBySlider,
                        // Solo la página visible y la vecina al
                        // deslizar: no se componen las 5 a la vez.
                        beyondViewportPageCount = 1
                    ) { page ->
                        when (page) {
                            0 -> SaludScreen(
                                state, vm,
                                onGoDrenaje = { goTab(2) },
                                onGoUso = { goTab(3) }
                            )
                            1 -> CargandoScreen(state, vm)
                            2 -> DrenajeScreen(state, vm)
                            3 -> UsoScreen(state, vm)
                            else -> if (showMods) {
                                ModsScreen(
                                    state, vm,
                                    onBack = { showMods = false }
                                )
                            } else {
                                AjustesScreen(
                                    state, vm,
                                    onOpenMods = { showMods = true },
                                    onOpenTutorial = { showTutorial = true },
                                    // Buscador de Ajustes (2.6.4):
                                    // resultados de otras pestañas
                                    // navegan a su pestaña.
                                    onOpenTab = { goTab(it) }
                                )
                            }
                        }
                    }
                  }
                }
            }
            if (showTutorial) {
                Box(
                    Modifier.fillMaxSize().background(p.background)
                        .statusBarsPadding().navigationBarsPadding()
                ) {
                    TutorialScreen(onClose = {
                        showTutorial = false
                        vm.markTutorialSeen()
                    })
                }
            }
            // Aviso de actualización dentro de la app, sobre el menú.
            val update = state.update
            if (update != null && update.versionCode != dismissedUpdate) {
                val ctx = LocalContext.current
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 92.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(p.surfaceAlt)
                        .border(1.dp, p.primary, RoundedCornerShape(8.dp))
                        .padding(14.dp)
                ) {
                    Text(
                        "Actualización disponible: Baterion ${update.versionName}",
                        color = p.text, fontSize = 16.sp, fontWeight = FontWeight.Bold
                    )
                    if (update.changes.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Novedades de esta versión:",
                            color = p.text, fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        UpdateChanges(
                            update.changes,
                            maxHeight = UPDATE_CHANGES_MAX_HEIGHT_DP.dp
                        )
                        if (update.changes.size > 3) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Desliza la lista para ver todas las novedades.",
                                color = p.textSecondary, fontSize = 12.sp
                            )
                        }
                    } else if (update.notes.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(update.notes, color = p.textSecondary, fontSize = 13.sp)
                    }
                    if (state.downloadingUpdate) {
                        Spacer(Modifier.height(10.dp))
                        ProgressBar(
                            if (state.updateProgress >= 0)
                                state.updateProgress / 100f else 0f
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            if (state.updateProgress >= 0)
                                "Descargando dentro de la app… ${state.updateProgress}%"
                            else "Descargando dentro de la app…",
                            color = p.textSecondary, fontSize = 13.sp
                        )
                    }
                    state.updateDownloadError?.let { err ->
                        Spacer(Modifier.height(8.dp))
                        Text(err, color = p.textSecondary, fontSize = 13.sp)
                    }
                    if (state.needsInstallPermission) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Android pide permitir que Baterion instale apps " +
                                "para actualizar sin salir de la app.",
                            color = p.textSecondary, fontSize = 13.sp
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            Modifier.clip(RoundedCornerShape(8.dp))
                                .background(p.primary)
                                .clickable {
                                    when {
                                        state.downloadingUpdate ->
                                            vm.cancelUpdateDownload()
                                        state.needsInstallPermission ->
                                            AppActions.openUnknownSourcesSettings(ctx)
                                        state.downloadedApkPath != null ->
                                            vm.installDownloadedUpdate()
                                        else -> vm.startUpdateDownload()
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 9.dp)
                        ) {
                            Text(
                                when {
                                    state.downloadingUpdate -> "Cancelar descarga"
                                    state.needsInstallPermission ->
                                        "Permitir en Ajustes"
                                    state.downloadedApkPath != null ->
                                        "Instalar actualización"
                                    state.updateDownloadError != null ->
                                        "Reintentar actualización"
                                    else -> "Actualizar ahora"
                                },
                                color = Color.White, fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Box(
                            Modifier.clip(RoundedCornerShape(8.dp))
                                .border(1.dp, p.border, RoundedCornerShape(8.dp))
                                .clickable {
                                    dismissedUpdate = update.versionCode
                                    vm.dismissUpdateNotification(update.versionCode)
                                }
                                .padding(horizontal = 16.dp, vertical = 9.dp)
                        ) {
                            Text(
                                "Ahora no",
                                color = p.textSecondary, fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
            // Menú inferior flotante esmerilado: translúcido con blur real del
            // contenido (Android 12+; antes, translucidez con borde). La activa
            // va en píldora naranja sólida con icono blanco, en todos los temas.
            val navTint = p.navBackground
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 12.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .hazeEffect(
                        state = hazeState,
                        style = HazeStyle(
                            backgroundColor = p.background,
                            tints = listOf(
                                HazeTint(
                                    navTint.copy(alpha = 0.62f)
                                )
                            ),
                            blurRadius = 22.dp
                        )
                    )
                    .border(1.dp, p.navBorder, RoundedCornerShape(26.dp))
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                tabs.forEachIndexed { index, t ->
                    val active = index == pagerState.currentPage
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(if (active) p.navActive else Color.Transparent)
                            .clickable { goTab(index) }
                            .padding(horizontal = 1.dp, vertical = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            t.icon, contentDescription = t.label,
                            tint = if (active) Color.White else p.textSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            t.label, fontSize = 11.5.sp, lineHeight = 14.sp,
                            color = if (active) Color.White else p.textSecondary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}
