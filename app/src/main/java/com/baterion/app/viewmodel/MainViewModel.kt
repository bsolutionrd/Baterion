package com.baterion.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.baterion.app.data.AppActions
import com.baterion.app.data.BatteryReader
import com.baterion.app.data.ChargeLimit
import com.baterion.app.data.ChargeLimitState
import com.baterion.app.data.Repository
import com.baterion.app.data.SessionState
import com.baterion.app.data.UpdateChecker
import com.baterion.app.data.UpdateInfo
import com.baterion.app.data.ReportData
import com.baterion.app.data.ReportImage
import com.baterion.app.data.UsageReader
import com.baterion.app.data.WakelockReader
import com.baterion.app.data.WakelockState
import com.baterion.app.data.AnimationScalesState
import com.baterion.app.data.DozeControl
import com.baterion.app.data.DozeRecordsResult
import com.baterion.app.data.ExtraBrightnessState
import com.baterion.app.data.Extras250
import com.baterion.app.data.HzControl
import com.baterion.app.data.Mods250
import com.baterion.app.data.RadioControl
import com.baterion.app.data.ResolutionState
import com.baterion.app.data.Features266AData
import com.baterion.app.data.Features266BData
import com.baterion.app.data.StatusBarIcons266Data
import com.baterion.app.data.WhitelistResult
import com.baterion.app.domain.BatterySystemInfo
import com.baterion.app.domain.Mods250Logic
import com.baterion.app.domain.Profiles250
import com.baterion.app.domain.ResolutionPreset
import com.baterion.app.domain.Features266B
import com.baterion.app.domain.Hz250
import com.baterion.app.domain.StatusBarIcons266
import com.baterion.app.db.ChargeSessionEnt
import com.baterion.app.db.FullReadingEnt
import com.baterion.app.db.LevelSample
import com.baterion.app.db.NightReportEnt
import com.baterion.app.db.UseSessionEnt
import com.baterion.app.domain.AppUsage
import com.baterion.app.domain.BatterySnapshot
import com.baterion.app.domain.Calc
import com.baterion.app.domain.CareScore
import com.baterion.app.domain.ChargeSessionInfo
import com.baterion.app.domain.DrainTestState
import com.baterion.app.domain.FullReading
import com.baterion.app.domain.HealthInfo
import com.baterion.app.domain.HealthMethod
import com.baterion.app.domain.LevelPoint
import com.baterion.app.domain.NightReport
import com.baterion.app.domain.ChargerAssessment
import com.baterion.app.domain.MonthHealth
import com.baterion.app.domain.PhoneInfo
import com.baterion.app.domain.Prediction
import com.baterion.app.domain.WakelockInfo
import com.baterion.app.domain.Prefs
import com.baterion.app.domain.SessionInfo
import com.baterion.app.domain.UseSessionInfo
import com.baterion.app.BaterionApp
import com.baterion.app.service.MonitorService
import com.baterion.app.ui.theme.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

data class UiState(
    val battery: BatterySnapshot = BatterySnapshot(),
    val prefs: Prefs = Prefs(),
    /** Preferencias ya leídas de disco (2.6.3): antes de esto el
     *  estado inicial no debe decidir nada, como el tutorial. */
    val prefsLoaded: Boolean = false,
    val usageAccess: Boolean = false,
    val apps: List<AppUsage> = emptyList(),
    val unusedApps: List<AppUsage> = emptyList(),
    val unusedDays: Int = 7,
    /** Apps olvidadas 30+ días con tamaño, de mayor a menor costo. */
    val forgottenApps: List<AppUsage> = emptyList(),
    val forgottenLoaded: Boolean = false,
    /** «¿A qué hora se me acaba?»; null = aún sin datos suficientes. */
    val prediction: Prediction? = null,
    val typicalRatePerHour: Double? = null,
    val monthHealth: List<MonthHealth> = emptyList(),
    val charger: ChargerAssessment? = null,
    val chargeStartTime: Long = 0L,
    val chargeStartLevel: Int = 0,
    val wakelockState: WakelockState = WakelockState.NO_INSTALADO,
    val wakelocks: List<WakelockInfo> = emptyList(),
    val wakelocksLoading: Boolean = false,
    val session: SessionInfo? = null,
    val health: HealthInfo = HealthInfo(null, null, "Sin datos todavía", emptyList(), null, null),
    val care: CareScore = CareScore(100, "Sin cargas registradas todavía", 0, emptyList()),
    val readings: List<FullReading> = emptyList(),
    val chargeHistory: List<ChargeSessionInfo> = emptyList(),
    val useHistory: List<UseSessionInfo> = emptyList(),
    val nightReports: List<NightReport> = emptyList(),
    val levelSeries: List<LevelPoint> = emptyList(),
    val sessionSeries: List<LevelPoint> = emptyList(),
    val currentSeries: List<Float> = emptyList(),
    val timeAt100Week: List<Pair<String, Float>> = emptyList(),
    val drainTest: DrainTestState = DrainTestState(),
    val phone: PhoneInfo? = null,
    val designCapacityMah: Int? = null,
    val shizukuInstalled: Boolean = false,
    val screenOnNow: Boolean = true,
    val update: UpdateInfo? = null,
    val checkingUpdate: Boolean = false,
    val updateMessage: String? = null,
    val downloadingUpdate: Boolean = false,
    val updateProgress: Int = -1,
    val updateDownloadError: String? = null,
    val needsInstallPermission: Boolean = false,
    val downloadedApkPath: String? = null,
    val installedVersionName: String = "",
    /** Diagnóstico de la última comprobación (2.1.4), para Ajustes. */
    val lastUpdateCheckAt: Long = 0L,
    val lastUpdateCheckResult: String = "",
    /** Sospechosa de la última noche (estimación por tiempo de uso). */
    val nightSuspect: AppUsage? = null,
    val chargeLimitState: ChargeLimitState = ChargeLimitState(),
    val chargeLimitMessage: String? = null,
    val chargeLimitBusy: Boolean = false,
    val cyclesOutlook: Calc.CyclesOutlook? = null,
    /** Límite vigente ahora (horario/cargador/hora objetivo), 2.3.0. */
    val effectiveLimitPct: Int? = null,
    val limitHistory: Map<Int, Long> = emptyMap(),
    val limitSavedCyclesEst: Double = 0.0,
    val heatPaused: Boolean = false,
    val fullByDecision: Calc.FullByDecision? = null,
    // ---- 2.4.0 ----
    val tempByDay: String = "",
    val netStats: String = "",
    val versionHistory: String = "",
    val weeklyRanking: List<Triple<String, Long, Long>> = emptyList(),
    val communityText: String? = null,
    val featuresMessage: String? = null,
    // ---- 2.5.0 Mods ----
    val modsMessage: String? = null,
    val modsBusy: Boolean = false,
    val modsHzState: HzControl.HzSystemState? = null,
    val modsHzMonitor: HzControl.HzMonitor? = null,
    /** Foto única Hz de pantalla (2.7.9): chip + 6 sliders salen
     *  solo de aquí; ninguna lectura vieja de prefs la revierte. */
    val hzPhoto: Hz250.HzPhoto? = null,
    val modsDozeWhitelist: WhitelistResult? = null,
    val modsDozeRecords: DozeRecordsResult? = null,
    val modsBatteryInfo: BatterySystemInfo? = null,
    val modsResolution: ResolutionState? = null,
    val modsAnimState: AnimationScalesState? = null,
    val modsExtraBrightness: ExtraBrightnessState? = null,
    val modsRadioState: Profiles250.RadioState? = null,
    val modsApplied: Mods250Logic.AppliedMods? = null,
    val limitAppliedHistory: String = "",
    // ---- 2.6.6 ----
    val icons266: StatusBarIcons266Data.State? = null,
    val icons266Message: String? = null,
    val wake266: Features266AData.WakeCheck? = null,
    val dayHistory266: List<Features266B.DayChargeHistory> = emptyList(),
    val features266Message: String? = null,
    val appWatcherMessage: String? = null
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = Repository(app)
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    private var prefsCache = Prefs()
    private var sessionCache = SessionState()
    private var readingsCache: List<FullReadingEnt> = emptyList()
    private var chargesCache: List<ChargeSessionEnt> = emptyList()
    private var usesCache: List<UseSessionEnt> = emptyList()
    private var nightsCache: List<NightReportEnt> = emptyList()
    private var samplesCache: List<LevelSample> = emptyList()

    init {
        viewModelScope.launch {
            combine(repo.prefsStore.prefs, repo.prefsStore.session) { p, s -> p to s }
                .collect { (p, s) ->
                    // 2.7.9: prefs tal cual; la foto Hz vive aparte
                    // en el estado y una emisión vieja no la toca.
                    prefsCache = p
                    sessionCache = s
                    _state.update { it.copy(prefsLoaded = true) }
                    migrateTutorialFlag(p)
                    recompute()
                }
        }
        viewModelScope.launch { repo.readings().collect { readingsCache = it; recompute() } }
        viewModelScope.launch { repo.chargeSessions().collect { chargesCache = it; recompute() } }
        viewModelScope.launch { repo.useSessions().collect { usesCache = it; recompute() } }
        viewModelScope.launch { repo.nightReports().collect { nightsCache = it; recompute() } }
        viewModelScope.launch {
            val since = System.currentTimeMillis() - 8L * 24 * 3600_000L
            repo.samplesSince(since).collect { samplesCache = it; recompute() }
        }
        refresh()
        // Aviso automático dentro de la app: comprobación al abrir y luego
        // cada minuto mientras la app esté en primer plano, sin depender
        // de deslizar. Fuera de la app avisa UpdateWorker con notificación.
        checkUpdate(manual = false)
        viewModelScope.launch {
            while (isActive) {
                delay(60_000L)
                if (BaterionApp.isForeground &&
                    System.currentTimeMillis() - lastUpdateCheckAt >= 60_000L
                ) {
                    checkUpdate(manual = false)
                }
            }
        }
    }

    /**
     * Busca una versión nueva en la web oficial. Es la única conexión de
     * red de la app y no envía datos del teléfono.
     */
    @Volatile
    private var lastUpdateCheckAt: Long = 0L

    fun checkUpdate(manual: Boolean) {
        if (_state.value.checkingUpdate) return
        lastUpdateCheckAt = System.currentTimeMillis()
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val pkg = runCatching {
                ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            }.getOrNull()
            val installedCode = pkg?.longVersionCode?.toInt() ?: 0
            val installedName = pkg?.versionName ?: ""
            _state.update {
                it.copy(
                    checkingUpdate = true,
                    installedVersionName = installedName,
                    updateMessage = if (manual) null else it.updateMessage
                )
            }
            val info = UpdateChecker.fetch()
            // Diagnóstico para Ajustes (2.1.4), igual que monitor/worker.
            runCatching {
                repo.prefsStore.updateSession {
                    it.copy(
                        lastUpdateCheckAt = System.currentTimeMillis(),
                        lastUpdateCheckResult =
                            UpdateChecker.checkResultText(info, installedCode)
                    )
                }
            }
            // Ver el banner NO marca la versión como avisada (2.0.10):
            // antes eso suprimía la notificación aunque el usuario no lo
            // hubiera visto o lo descartara sin actualizar. Solo el
            // «Ahora no» explícito o la notificación publicada marcan.
            _state.update { st ->
                when {
                    info == null -> st.copy(
                        checkingUpdate = false,
                        updateMessage = if (manual)
                            "No se pudo comprobar ahora. Revisa tu conexión e inténtalo otra vez."
                        else st.updateMessage
                    )
                    UpdateChecker.isNewer(info, installedCode) -> {
                        // Pendiente de avisar fuera si sale sin actualizar
                        // ni pulsar «Ahora no» (2.1.1).
                        BaterionApp.pendingUpdateCode =
                            if (UpdateChecker.shouldScheduleExitNotification(
                                    info.versionCode,
                                    sessionCache.lastNotifiedUpdateCode,
                                    prefsCache.updateNotifyOn
                                )
                            ) info.versionCode else 0
                        st.copy(
                        checkingUpdate = false,
                        update = info,
                        updateMessage = "Hay una versión nueva: Baterion ${info.versionName}."
                        )
                    }
                    else -> {
                        BaterionApp.pendingUpdateCode = 0
                        st.copy(
                        checkingUpdate = false,
                        update = null,
                        updateMessage = if (manual)
                            "Ya tienes la última versión (Baterion $installedName)."
                        else st.updateMessage
                        )
                    }
                }
            }
        }
    }

    private var updateJob: Job? = null

    /**
     * Actualiza dentro de la propia app: descarga el APK con progreso y,
     * al terminar, abre el instalador del sistema para instalar encima.
     * Sin mandar al navegador.
     */
    fun startUpdateDownload() {
        val info = _state.value.update ?: return
        // Ya está actualizando: no avisar fuera de esta versión.
        BaterionApp.pendingUpdateCode = 0
        if (_state.value.downloadingUpdate) return
        // Si ya se descargó y solo falta el permiso, instalar directamente.
        val existing = _state.value.downloadedApkPath?.let { File(it) }
        if (existing != null && existing.exists()) {
            installDownloadedUpdate(); return
        }
        _state.update {
            it.copy(downloadingUpdate = true, updateProgress = -1,
                updateDownloadError = null, needsInstallPermission = false)
        }
        updateJob = viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val dest = File(ctx.cacheDir, "updates/Baterion-${info.versionName}.apk")
            try {
                val file = UpdateChecker.downloadApk(
                    url = info.url, dest = dest,
                    isCancelled = { !isActive },
                    onProgress = { pct ->
                        _state.update { it.copy(updateProgress = pct) }
                    }
                )
                ensureActive()
                if (file == null) {
                    _state.update {
                        it.copy(downloadingUpdate = false,
                            updateDownloadError = "No se pudo descargar la " +
                                "actualización. Revisa tu conexión e inténtalo otra vez.")
                    }
                } else {
                    _state.update {
                        it.copy(downloadingUpdate = false, updateProgress = 100,
                            downloadedApkPath = file.absolutePath)
                    }
                    installDownloadedUpdate()
                }
            } catch (e: CancellationException) {
                dest.delete()
                _state.update {
                    it.copy(downloadingUpdate = false, updateProgress = -1,
                        updateMessage = "Descarga cancelada.")
                }
            }
        }
    }

    fun cancelUpdateDownload() { updateJob?.cancel() }

    /** Instala el APK descargado, o pide el permiso si Android lo exige. */
    fun installDownloadedUpdate() {
        val ctx = getApplication<Application>()
        val path = _state.value.downloadedApkPath ?: return
        if (!AppActions.canInstallPackages(ctx)) {
            _state.update {
                it.copy(needsInstallPermission = true,
                    updateMessage = "Para actualizar dentro de la app, Android " +
                        "pide permitir que Baterion instale apps. Actívalo y " +
                        "vuelve: la actualización ya está descargada.")
            }
            return
        }
        _state.update { it.copy(needsInstallPermission = false) }
        if (!AppActions.installApk(ctx, File(path))) {
            _state.update {
                it.copy(updateDownloadError = "Android no abrió el instalador. " +
                    "Inténtalo otra vez.")
            }
        }
    }

    /** Lectura en vivo: batería, apps y un paso del registro. La UI lo llama cada 2 s. */
    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val snap = BatteryReader.read(ctx)
            val screenOn = BatteryReader.isScreenOn(ctx)
            repo.tick(snap = snap, screenOn = screenOn)
                .forEach { com.baterion.app.data.AlertNotifier.show(ctx, it) }
            val access = UsageReader.hasAccess(ctx)
            val midnight = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val since = if (!snap.pluggedIn && sessionCache.unplugTime > midnight)
                sessionCache.unplugTime else midnight
            val rawApps = if (access) UsageReader.readApps(ctx, since) else emptyList()
            val usedPct = (sessionCache.unplugLevel - snap.level).coerceAtLeast(1).toDouble()
            val apps = Calc.estimateApps(rawApps, usedPct, prefsCache.capacityMah)
            val lastNight = nightsCache.firstOrNull()
            val suspect = if (access && lastNight != null) {
                Calc.nightSuspect(UsageReader.readApps(ctx, lastNight.start))
            } else null
            val weekMs = 7L * 24 * 3600_000L
            val nowMs2 = System.currentTimeMillis()
            val ranking = if (access) {
                val thisWeek = UsageReader.readApps(ctx, nowMs2 - weekMs)
                val prevWeek = UsageReader.readApps(ctx, nowMs2 - 2 * weekMs)
                // readApps acumula desde la fecha: la semana anterior es la
                // diferencia entre 14 días y 7 días (estimación por tiempo).
                val prevByPkg = prevWeek.associateBy { it.packageName }
                thisWeek.map { app ->
                    val prevTotal = prevByPkg[app.packageName]
                        ?.let { it.fgMinutes + it.bgMinutes } ?: 0L
                    val curTotal = app.fgMinutes + app.bgMinutes
                    Triple(app.label, curTotal, (prevTotal - curTotal).coerceAtLeast(0L))
                }.sortedByDescending { it.second }.take(10)
            } else emptyList()
            val effReal = repo.effectiveLimit(prefsCache, snap, sessionCache)
            _state.update { st ->
                st.copy(
                    battery = snap,
                    weeklyRanking = ranking,
                    effectiveLimitPct = effReal ?: st.effectiveLimitPct,
                    usageAccess = access,
                    apps = apps,
                    screenOnNow = screenOn,
                    nightSuspect = suspect,
                    chargeLimitState = ChargeLimit.read(ctx),
                    phone = BatteryReader.phoneInfo(ctx),
                    designCapacityMah = BatteryReader.designCapacityMah(ctx),
                    shizukuInstalled = UsageReader.shizukuInstalled(ctx),
                    wakelockState = if (st.wakelocks.isEmpty())
                        WakelockReader.state(ctx) else st.wakelockState,
                    currentSeries = (st.currentSeries + (snap.currentMa?.toFloat() ?: 0f))
                        .takeLast(60)
                )
            }
            recompute()
        }
    }

    fun loadUnused(days: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val list = UsageReader.unusedApps(ctx, days)
            _state.update { it.copy(unusedApps = list, unusedDays = days) }
        }
    }

    /** Apps olvidadas: 30+ días sin uso, con tamaño; sistema incluido
     *  (sin botón de desinstalar en la UI). */
    fun loadForgotten(force: Boolean = false) {
        if (_state.value.forgottenLoaded && !force) return
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val list = UsageReader.unusedApps(ctx, 30, includeSystem = true)
                .sortedByDescending { it.sizeBytes }
            _state.update { it.copy(forgottenApps = list, forgottenLoaded = true) }
        }
    }

    /** Tras desinstalar (o al llegar PACKAGE_REMOVED): la app sale de
     *  todas las listas al instante y se recargan uso, sin uso y
     *  olvidadas con sus totales, sin salir ni refrescar a mano. */
    fun onPackageRemoved(pkg: String) {
        _state.update { st ->
            st.copy(
                apps = com.baterion.app.domain.Calc.withoutPackage(st.apps, pkg) { it.packageName },
                unusedApps = com.baterion.app.domain.Calc.withoutPackage(st.unusedApps, pkg) { it.packageName },
                forgottenApps = com.baterion.app.domain.Calc.withoutPackage(st.forgottenApps, pkg) { it.packageName }
            )
        }
        refresh()
        loadUnused(_state.value.unusedDays)
        loadForgotten(force = true)
    }

    /** Al volver del desinstalador si canceló: recargar igual, la app
     *  sigue en la lista porque sigue instalada. */
    fun refreshAppLists() {
        refresh()
        loadUnused(_state.value.unusedDays)
        loadForgotten(force = true)
    }

    /** Wakelocks reales vía Shizuku; estados honestos si falta algo. */
    fun refreshWakelocks() {
        if (_state.value.wakelocksLoading) return
        _state.update { it.copy(wakelocksLoading = true) }
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val result = WakelockReader.read(ctx)
            _state.update {
                it.copy(
                    wakelocksLoading = false,
                    wakelockState = result.state,
                    wakelocks = result.wakelocks
                )
            }
        }
    }

    fun requestShizukuAuthorization() {
        WakelockReader.requestAuthorization { granted ->
            if (granted) {
                refreshWakelocks()
            } else {
                _state.update { it.copy(wakelockState = WakelockState.SIN_AUTORIZAR) }
            }
        }
    }

    private fun recompute() {
        val snap = _state.value.battery
        val prefs = prefsCache
        val s = sessionCache
        val capacity = prefs.capacityMah

        val readings = readingsCache.map {
            FullReading(it.time, it.mah, Calc.healthPercent(it.mah, capacity) ?: 0.0)
        }
        val charges = chargesCache.map {
            ChargeSessionInfo(it.start, it.end, it.fromLevel, it.toLevel,
                it.maxWatts, it.maxTempC, it.estCapacityMah)
        }
        val uses = usesCache.map {
            UseSessionInfo(it.start, it.end, it.fromLevel, it.toLevel,
                it.screenOnMin, it.perHour, it.screenPerFullChargeMin)
        }
        val nights = nightsCache.map {
            NightReport(it.start, it.end, it.fromLevel, it.toLevel, it.perHour)
        }

        // Salud real con jerarquía: lecturas al 100% > estimaciones al cargar
        // > estimación inmediata. La inmediata está desde la primera apertura
        // a cualquier nivel, con corrección de no-linealidad del medidor
        // (sin corregir, al 23% daba un imposible 102,5%). Si sysfs expone la
        // capacidad plena, esa lectura directa manda sobre la extrapolación.
        val last7 = readings.take(7).map { it.mah }
        val estCaps = charges.mapNotNull { it.estCapacityMah }.take(5)
        val counterMah = snap.chargeCounterMah ?: snap.energyCounterMah
        val sysfsMah = snap.sysfsFullMah?.takeIf { it in (capacity / 2)..(capacity * 110 / 100) }
        val instantMah = sysfsMah ?: Calc.instantCapacityMah(counterMah, snap.level, capacity)
        val instantConfidence = if (sysfsMah != null) "media"
            else Calc.instantConfidence(snap.level)
        val combined = Calc.combineHealth(
            last7, estCaps, instantMah, capacity, instantConfidence
        )
        val methods = mutableListOf<HealthMethod>()
        Calc.median(last7)?.let { medianFull ->
            methods += HealthMethod(
                "Lecturas de carga completa",
                "Valor central de tus últimas ${last7.size} lecturas al 100%",
                medianFull, Calc.healthPercent(medianFull, capacity)
            )
        }
        Calc.median(estCaps)?.let { medianEst ->
            methods += HealthMethod(
                "Estimaciones al cargar",
                "De ${estCaps.size} cargas grandes que terminaron al 90% o más",
                medianEst, Calc.healthPercent(medianEst, capacity)
            )
        }
        if (instantMah != null) {
            methods += HealthMethod(
                if (sysfsMah != null) "Capacidad plena del sistema"
                else "Estimación inmediata desde el contador",
                if (sysfsMah != null)
                    "Leída del medidor de batería de tu teléfono · confianza media"
                else
                    "Contador de carga al ${snap.level}%, corregido por la " +
                        "no-linealidad del medidor · confianza $instantConfidence",
                instantMah, Calc.healthPercent(instantMah, capacity)
            )
        }
        val health = HealthInfo(
            realPercent = combined.percent,
            realMah = combined.realMah,
            confidence = combined.confidence,
            methods = methods,
            lastFull = readings.firstOrNull(),
            averageLast5 = readings.take(5).map { it.percent }
                .takeIf { it.isNotEmpty() }?.average(),
            overCap = combined.overCap,
            provisional = combined.provisional
        )

        // Puntuación de cuidado desde el historial real de cargas.
        val last33 = charges.take(33)
        val at100 = Repository.parseAt100(s.timeAt100ByDay)
        val hoursAt100PerDay = at100.values.sum() / 3600.0 / 7.0
        val care = Calc.careScore(
            charges = last33.size,
            chargesOver95 = last33.count { it.toLevel > 95 },
            hoursAt100PerDay = hoursAt100PerDay,
            hotCharges = last33.count { it.maxTempC >= 40.0 },
            maxTempC = last33.maxOfOrNull { it.maxTempC } ?: 0.0,
            lowStartCharges = last33.count { it.fromLevel <= 10 },
            longNightCharges = last33.count {
                it.durationMin >= 180 && (hourOf(it.start) >= 21 || hourOf(it.start) < 6)
            }
        )

        // Sesión actual y tasas encendida/apagada desde las muestras de nivel.
        val session = if (s.unplugTime > 0 && !snap.pluggedIn) {
            val points = samplesCache.filter { it.time >= s.unplugTime }
            var dropOn = 0.0; var dropOff = 0.0; var hoursOn = 0.0; var hoursOff = 0.0
            for (i in 1 until points.size) {
                val prev = points[i - 1]; val cur = points[i]
                val dtH = (cur.time - prev.time) / 3600000.0
                if (dtH <= 0 || dtH > 3) continue
                val drop = (prev.level - cur.level).coerceAtLeast(0).toDouble()
                if (prev.screenOn) { dropOn += drop; hoursOn += dtH }
                else { dropOff += drop; hoursOff += dtH }
            }
            val rateOn = if (hoursOn >= 0.25) dropOn / hoursOn else null
            val rateOff = if (hoursOff >= 0.25) dropOff / hoursOff else null
            val used = (s.unplugLevel - snap.level).coerceAtLeast(0)
            val screenMin = s.screenOnSec / 60
            SessionInfo(
                unplugTime = s.unplugTime,
                unplugLevel = s.unplugLevel,
                screenOnMin = screenMin,
                screenOffMin = s.screenOffSec / 60,
                usedPercent = used,
                deepSleepPercent = rateOff?.let { deepSleepEstimate(it) },
                drainOnPerHour = rateOn,
                drainOffPerHour = rateOff,
                screenPerFullChargeMin = if (used > 5) screenMin * 100 / used else null
            )
        } else null

        // Tiempo al 100% de la semana (etiqueta corta por día).
        val week = (6 downTo 0).map { back ->
            val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -back) }
            val key = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
            val label = SimpleDateFormat("EEE", Locale("es")).format(cal.time)
                .replace(".", "").take(3)
            label to ((at100[key] ?: 0L) / 3600f)
        }

        val todayStart = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val series = samplesCache.filter { it.time >= todayStart }
            .map { LevelPoint(it.time, it.level, it.screenOn, it.charging) }

        // Curva desde la desconexión (vista previa): punto inicial de la
        // desconexión, muestras reales guardadas y nivel actual.
        val sessionSeries = if (s.unplugTime > 0) {
            buildList {
                add(LevelPoint(s.unplugTime, s.unplugLevel, true, false))
                samplesCache.filter { it.time > s.unplugTime }
                    .forEach { add(LevelPoint(it.time, it.level, it.screenOn, it.charging)) }
                val now = System.currentTimeMillis()
                if (last().time < now) {
                    add(LevelPoint(now, snap.level, _state.value.screenOnNow, snap.pluggedIn))
                }
            }
        } else emptyList()

        // «¿A qué hora se me acaba?» con el ritmo real desde la desconexión.
        val prediction = Calc.prediction(
            level = snap.level, unplugLevel = s.unplugLevel,
            unplugTime = s.unplugTime, now = System.currentTimeMillis(),
            charging = snap.pluggedIn
        )
        val typicalRate = Calc.typicalRatePerHour(uses.map { it.perHour })
            ?: prediction?.ratePerHour

        // Salud mes a mes: firmes (carga completa) separadas de las
        // estimadas al cargar y de la inmediata de hoy.
        val healthPoints = mutableListOf<Triple<Long, Double, Boolean>>()
        readings.forEach { healthPoints += Triple(it.time, it.percent, true) }
        charges.forEach { charge ->
            charge.estCapacityMah?.let { mah ->
                Calc.healthPercent(mah, capacity)?.let { pct ->
                    healthPoints += Triple(charge.end, pct, false)
                }
            }
        }
        instantMah?.let { mah ->
            Calc.healthPercent(mah, capacity)?.let { pct ->
                healthPoints += Triple(System.currentTimeMillis(), pct, false)
            }
        }
        val monthHealth = Calc.monthlyHealth(healthPoints)

        // Detector de cargador malo contra las cargas anteriores.
        val currentChargeRate = if (snap.pluggedIn && s.chargeStartTime > 0L) {
            val mins = (System.currentTimeMillis() - s.chargeStartTime) / 60000L
            val gained = snap.level - s.chargeStartLevel
            if (mins >= 15 && gained >= 1) gained / (mins / 60.0) else null
        } else {
            null
        }
        val charger = Calc.chargerAssessment(
            charging = snap.charging, level = snap.level,
            currentWatts = snap.watts, currentTempC = snap.tempC,
            currentRatePerHour = currentChargeRate, history = charges
        )

        // Límite vigente y hora objetivo (2.3.0), misma lógica que el monitor.
        val nowMs = System.currentTimeMillis()
        val fullBy = if (prefs.fullByOn) {
            val rates = charges.filter { it.durationMin > 0 && it.toLevel > it.fromLevel }
                .map { (it.toLevel - it.fromLevel) / (it.durationMin / 60.0) }
            Calc.fullByDecision(
                nowMs, prefs.fullByHour, prefs.fullByMinute,
                snap.level, prefs.fullByTargetPct, Calc.medianDouble(rates)
            )
        } else null
        val effLimit = Calc.effectiveLimitPct(
            limitOn = prefs.chargeLimitOn, baseLimitPct = prefs.chargeLimitPct,
            scheduleOn = prefs.limitScheduleOn, hour = hourOf(nowMs),
            nightLimitPct = prefs.nightLimitPct, dayLimitPct = prefs.dayLimitPct,
            nightStartHour = prefs.nightStartHour, nightEndHour = prefs.nightEndHour,
            chargerLimitOn = prefs.chargerLimitOn, pluggedIn = snap.pluggedIn,
            maxWattsThisCharge = s.chargeMaxWatts.takeIf { it > 0 },
            fastThresholdW = prefs.fastThresholdW,
            fastLimitPct = prefs.fastLimitPct, slowLimitPct = prefs.slowLimitPct,
            fullByOn = prefs.fullByOn, fullByState = fullBy?.state,
            fullByTargetPct = prefs.fullByTargetPct
        )

        _state.update { st ->
            st.copy(
                prefs = prefs,
                effectiveLimitPct = effLimit,
                limitHistory = Calc.parseLimitHistory(s.limitHistory),
                limitSavedCyclesEst = s.limitSavedCyclesEst,
                heatPaused = s.heatPaused,
                fullByDecision = fullBy,
                tempByDay = s.tempByDay,
                limitAppliedHistory = s.limitAppliedHistory,
                netStats = s.netStats,
                versionHistory = s.versionHistory,
                lastUpdateCheckAt = s.lastUpdateCheckAt,
                lastUpdateCheckResult = s.lastUpdateCheckResult,
                prediction = prediction,
                typicalRatePerHour = typicalRate,
                monthHealth = monthHealth,
                charger = charger,
                chargeStartTime = s.chargeStartTime,
                chargeStartLevel = s.chargeStartLevel,
                session = session,
                health = health,
                care = care,
                readings = readings,
                chargeHistory = charges,
                useHistory = uses,
                nightReports = nights,
                levelSeries = series,
                sessionSeries = sessionSeries,
                timeAt100Week = week,
                cyclesOutlook = Calc.cyclesOutlook(
                    health.realPercent, prefs.cyclesCounted,
                    prefs.cyclesSince, System.currentTimeMillis()
                ),
                drainTest = DrainTestState(
                    running = s.drainTestStart > 0,
                    startTime = s.drainTestStart,
                    startLevel = s.drainTestLevel,
                    resultPerHour = s.drainTestResult.takeIf { it >= 0 },
                    resultMinutes = s.drainTestMinutes
                )
            )
        }
    }

    /** Estimación honesta de suspensión profunda desde el drenaje en reposo:
     *  dormido ≈0,3 %/h, despierto sin uso ≈6 %/h. Se etiqueta como estimada. */
    private fun deepSleepEstimate(rateOff: Double): Int =
        ((6.0 - rateOff) / (6.0 - 0.3) * 100).roundToInt().coerceIn(0, 100)

    private fun hourOf(time: Long): Int =
        Calendar.getInstance().apply { timeInMillis = time }.get(Calendar.HOUR_OF_DAY)

    // ---- Acciones de ajustes ----
    private fun editPrefs(transform: (Prefs) -> Prefs) {
        viewModelScope.launch { repo.prefsStore.update(transform) }
    }

    fun setTheme(mode: ThemeMode) = editPrefs { it.copy(themeMode = mode) }
    // ---- 2.6.0 ----
    fun markTutorialSeen() = editPrefs {
        it.copy(
            tutorialSeenVersion =
                com.baterion.app.domain.TutorialGate.SEEN_VERSION
        )
    }
    private var tutorialMigrationDone = false

    /**
     * 2.6.3: si la app ya existía antes (actualización), el tutorial
     * se marca visto sin mostrarse nunca solo. Solo una instalación
     * nueva lo ve, una vez; queda en Ajustes.
     */
    private fun migrateTutorialFlag(p: Prefs) {
        if (tutorialMigrationDone) return
        tutorialMigrationDone = true
        val fresh = runCatching {
            val ctx = getApplication<Application>()
            val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            com.baterion.app.domain.TutorialGate.isFreshInstall(
                info.firstInstallTime, info.lastUpdateTime
            )
        }.getOrDefault(false)
        if (com.baterion.app.domain.TutorialGate.shouldMigrateSeen(
                prefsLoaded = true,
                tutorialSeenVersion = p.tutorialSeenVersion,
                freshInstall = fresh
            )
        ) {
            markTutorialSeen()
        }
    }

    /** ¿Instalación nueva de verdad? Para el tutorial (2.6.3). */
    fun isFreshInstall(): Boolean = runCatching {
        val ctx = getApplication<Application>()
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        com.baterion.app.domain.TutorialGate.isFreshInstall(
            info.firstInstallTime, info.lastUpdateTime
        )
    }.getOrDefault(false)

    fun applyPreset260(preset: com.baterion.app.domain.Features260.ChargePreset) {
        editPrefs { com.baterion.app.domain.Features260.applyPreset(it, preset) }
        viewModelScope.launch {
            kotlinx.coroutines.delay(300)
            runCatching { repo.ensureChargeLimit() }
        }
    }
    fun setSmartAlarm(on: Boolean) = editPrefs { it.copy(smartAlarmOn = on) }
    fun setForgetPlug(on: Boolean, hour: Int, pct: Int) = editPrefs {
        it.copy(forgetPlugOn = on, forgetPlugHour = hour.coerceIn(0, 23),
            forgetPlugPct = pct.coerceIn(5, 95))
    }
    fun setAirplaneNight(on: Boolean, start: Int, end: Int) = editPrefs {
        it.copy(airplaneNightOn = on, airplaneStartHour = start.coerceIn(0, 23),
            airplaneEndHour = end.coerceIn(0, 23))
    }
    fun setDndLow(on: Boolean, pct: Int) = editPrefs {
        it.copy(dndLowOn = on, dndLowPct = pct.coerceIn(5, 50))
    }
    fun setUnstableCharger(on: Boolean) = editPrefs { it.copy(unstableChargerOn = on) }
    fun setSwollenAlert(on: Boolean) = editPrefs { it.copy(swollenAlertOn = on) }
    fun setPocketPro(on: Boolean) = editPrefs { it.copy(pocketProOn = on) }
    fun setWirelessLimit(on: Boolean, pct: Int, heatC: Int) = editPrefs {
        it.copy(wirelessLimitOn = on, wirelessLimitPct = pct.coerceIn(40, 100),
            wirelessHeatAlertC = heatC.coerceIn(35, 50))
    }
    fun applyAppSaving(pkg: String, label: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val plan = com.baterion.app.domain.Features260Extra.appSavingPlan(
                pkg, label
            )
            val result = com.baterion.app.data.AppSaving260.apply(
                getApplication(), pkg, plan.effectiveBucket
            )
            _state.update { it.copy(modsMessage = result.message) }
        }
    }
    // ---- 2.7.5 vigilante de apps gastonas ----
    fun setAppWatcher(
        on: Boolean, bgMinutes: Int, screenMinutes: Int, calmHours: Int
    ) = editPrefs {
        it.copy(
            appWatcherOn = on,
            appWatcherBgMinutes = bgMinutes.coerceIn(15, 1440),
            appWatcherScreenMinutes = screenMinutes.coerceIn(30, 1440),
            appWatcherCalmHours = calmHours.coerceIn(1, 72)
        )
    }

    /** «Revisar ahora» (2.8.1): revisión inmediata, sin esperar
     *  los 30 min. Honesto si está apagado o sin Acceso de uso. */
    fun checkAppWatcherNow() {
        val prefs = _state.value.prefs
        if (!prefs.appWatcherOn) {
            _state.update {
                it.copy(
                    appWatcherMessage = "Está apagado: enciende " +
                        "«Desactivar apps gastonas automáticamente» " +
                        "y vuelve a tocar Revisar ahora."
                )
            }
            return
        }
        _state.update {
            it.copy(appWatcherMessage = "Revisando ahora…")
        }
        viewModelScope.launch(Dispatchers.IO) {
            val msg = runCatching {
                val app = getApplication<android.app.Application>()
                if (!com.baterion.app.data.UsageReader.hasAccess(app)) {
                    "Falta el Acceso de uso: sin él no se puede " +
                        "saber qué app gasta en segundo plano."
                } else {
                    val alerts = com.baterion.app.data.AppWatcher.check(
                        app, prefs, _state.value.battery.pluggedIn,
                        force = true
                    )
                    if (alerts.isEmpty()) {
                        "Revisión hecha: ninguna app pasó tu " +
                            "umbral ahora."
                    } else {
                        alerts.joinToString("\n") { it.title }
                    }
                }
            }.getOrElse { "No se pudo revisar: ${it.message}" }
            _state.update { it.copy(appWatcherMessage = msg) }
        }
    }

    fun reactivateWatchedApp(packageName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val msg = runCatching {
                com.baterion.app.data.AppWatcher.reactivate(
                    getApplication(), packageName
                )
            }.getOrElse { "No se pudo reactivar: ${it.message}" }
            _state.update { it.copy(appWatcherMessage = msg) }
        }
    }

    /** Lista blanca: esa app nunca se restringe sola. */
    fun setWatchedAppWhitelisted(packageName: String, whitelisted: Boolean) {
        editPrefs { prefs ->
            val current = com.baterion.app.domain.AppWatcher275
                .decodeWhitelist(prefs.appWatcherWhitelist)
            val updated = if (whitelisted) {
                current + packageName
            } else {
                current - packageName
            }
            prefs.copy(
                appWatcherWhitelist = com.baterion.app.domain.AppWatcher275
                    .encodeWhitelist(updated)
            )
        }
    }

    fun setNotifFields(level: Boolean, limit: Boolean, hz: Boolean, temp: Boolean) =
        editPrefs {
            it.copy(notifShowLevel = level, notifShowLimit = limit,
                notifShowHz = hz, notifShowTemp = temp)
        }
    fun setNotifExtra(drain: Boolean, current: Boolean, voltage: Boolean, eta: Boolean) =
        editPrefs {
            it.copy(notifShowDrain = drain, notifShowCurrent = current,
                notifShowVoltage = voltage, notifShowEta = eta)
        }
    fun setCapacity(mah: Int) = editPrefs { it.copy(capacityMah = mah.coerceIn(500, 20000)) }
    fun setSettingsPercent(pct: Int?) = editPrefs { it.copy(settingsPercent = pct) }
    fun setLanguage(lang: String) = editPrefs { it.copy(language = lang) }
    fun repeatSetup() = editPrefs { it.copy(setupDone = false) }
    fun toggleTip(id: Int) = editPrefs {
        it.copy(appliedTips = if (id in it.appliedTips) it.appliedTips - id else it.appliedTips + id)
    }
    fun toggleChecklist(id: String) = editPrefs {
        it.copy(checklistDone = if (id in it.checklistDone) it.checklistDone - id
            else it.checklistDone + id)
    }
    fun setHideNotification(on: Boolean) = editPrefs { it.copy(hideNotification = on) }
    fun setChargeAlert(on: Boolean, pct: Int) =
        editPrefs { it.copy(chargeAlertOn = on, chargeAlertPct = pct.coerceIn(50, 100)) }
    fun setTempAlert(on: Boolean, c: Int) =
        editPrefs { it.copy(tempAlertOn = on, tempAlertC = c.coerceIn(35, 50)) }
    fun setNightDetect(on: Boolean) = editPrefs { it.copy(nightDetectOn = on) }
    fun setMorningSummary(on: Boolean) = editPrefs { it.copy(morningSummaryOn = on) }
    fun setMorningSummaryHour(hour: Int) =
        editPrefs { it.copy(morningSummaryHour = hour.coerceIn(0, 23)) }
    fun setAbnormalDrainAlert(on: Boolean) =
        editPrefs { it.copy(abnormalDrainAlertOn = on) }
    fun setAdvanced(on: Boolean) = editPrefs { it.copy(advancedOn = on) }
    fun setUpdateNotify(on: Boolean) = editPrefs { it.copy(updateNotifyOn = on) }
    fun setPocketMode(on: Boolean) = editPrefs { it.copy(pocketModeOn = on) }
    fun setHeatChargeAlert(on: Boolean) = editPrefs { it.copy(heatChargeAlertOn = on) }
    // ---- 2.3.0 ----
    fun setLimitSchedule(on: Boolean, nightPct: Int, dayPct: Int, start: Int, end: Int) =
        editPrefs {
            it.copy(
                limitScheduleOn = on,
                nightLimitPct = nightPct.coerceIn(40, 100),
                dayLimitPct = dayPct.coerceIn(40, 100),
                nightStartHour = start.coerceIn(0, 23),
                nightEndHour = end.coerceIn(0, 23)
            )
        }
    fun setChargerLimit(on: Boolean, fastPct: Int, slowPct: Int, thresholdW: Int) =
        editPrefs {
            it.copy(
                chargerLimitOn = on,
                fastLimitPct = fastPct.coerceIn(40, 100),
                slowLimitPct = slowPct.coerceIn(40, 100),
                fastThresholdW = thresholdW.coerceIn(5, 60)
            )
        }
    fun setHeatPause(on: Boolean, tempC: Int) =
        editPrefs { it.copy(heatPauseOn = on, heatPauseTempC = tempC.coerceIn(38, 50)) }
    fun setLoudLimitAlert(on: Boolean) = editPrefs { it.copy(loudLimitAlertOn = on) }
    fun setFullBy(on: Boolean, hour: Int, minute: Int, targetPct: Int) =
        editPrefs {
            it.copy(
                fullByOn = on, fullByHour = hour.coerceIn(0, 23),
                fullByMinute = minute.coerceIn(0, 59),
                fullByTargetPct = targetPct.coerceIn(40, 100)
            )
        }
    fun setCableAlert(on: Boolean) = editPrefs { it.copy(cableAlertOn = on) }
    fun setWeeklySummary(on: Boolean, day: Int, hour: Int) =
        editPrefs {
            it.copy(
                weeklySummaryOn = on, weeklySummaryDay = day.coerceIn(1, 7),
                weeklySummaryHour = hour.coerceIn(0, 23)
            )
        }
    fun setChargeLimitPrefs(
        on: Boolean, limitPct: Int, rechargePct: Int, applyRecharge: Boolean,
        passOn: Boolean, passPct: Int
    ) {
        editPrefs {
            val (limit, recharge, pass) = Calc.validChargeThresholds(
                limitPct, rechargePct, passPct, limitOn = on
            )
            it.copy(
                chargeLimitOn = on, chargeLimitPct = limit,
                rechargeLevelPct = recharge,
                rechargeApplyAfterMax = applyRecharge,
                passThroughOn = passOn, passThroughPct = pass,
                // La alerta de límite suena en el límite elegido.
                chargeAlertPct = if (on) limit else it.chargeAlertPct
            )
        }
        // 2.7.4: guardar (interruptor, slider o límite) reconcilia el
        // bypass en el momento, sin esperar al tick: por debajo del
        // umbral manual queda apagado y la carga sigue normal.
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repo.reconcilePassThrough() }
            _state.update {
                it.copy(
                    chargeLimitState = ChargeLimit.read(
                        getApplication<Application>()
                    )
                )
            }
        }
    }

    /** Aplica el límite en el limitador de Samsung (vía Shizuku si falta
     *  el permiso) y deja el resultado honesto en pantalla. */
    fun applyChargeLimit() {
        if (_state.value.chargeLimitBusy) return
        _state.update { it.copy(chargeLimitBusy = true, chargeLimitMessage = null) }
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val p = prefsCache
            val eff = _state.value.effectiveLimitPct
            val wanted = eff ?: p.chargeLimitPct
            val msg = when {
                // 2.7.5: 100% es cargar completo, no «Máxima 100».
                (p.chargeLimitOn || eff != null) && wanted >= 100 ->
                    ChargeLimit.disable(ctx) +
                        " Con 100% no se pone Máxima: carga completo."
                p.chargeLimitOn || eff != null -> ChargeLimit.apply(
                    ctx, wanted,
                    p.rechargeLevelPct, p.rechargeApplyAfterMax
                )
                else -> ChargeLimit.disable(ctx)
            }
            var passMsg = ""
            if (p.passThroughOn) {
                val snap = BatteryReader.read(ctx)
                // Umbral manual tal cual (2.7.4): no se iguala al
                // límite; por debajo de él se apaga y carga normal.
                val passThr = Calc.effectivePassThroughPct(
                    p.passThroughPct, p.chargeLimitOn, p.chargeLimitPct, eff
                )
                val want = Calc.passThroughDecision(
                    enabled = true, pluggedIn = snap.pluggedIn,
                    level = snap.level, passPct = p.passThroughPct,
                    limitOn = p.chargeLimitOn, limitPct = p.chargeLimitPct,
                    effectiveLimitPct = eff
                )
                if (ChargeLimit.hasPermission(ctx) || ChargeLimit.grantViaShizuku(ctx)) {
                    // Solo se afirma activo con lectura de vuelta en 1.
                    val ok = ChargeLimit.putPassThrough(ctx, want) &&
                        ChargeLimit.read(ctx).passThrough == if (want) 1 else 0
                    passMsg = when {
                        ok && want ->
                            " Modo de paso activo: usando el cargador, " +
                                "batería en pausa. El % se quedará quieto " +
                                "a propósito: no entra carga a la batería, " +
                                "el teléfono usa la energía del cargador. " +
                                "Eso es lo correcto, no un fallo."
                        ok ->
                            " " + Calc.passThroughWaitingText(
                                snap.level, passThr
                            )
                        want ->
                            " El modo de paso no se activó: revisa que el " +
                                "cargador sea USB-PD PPS de 25 W o más, que " +
                                "tu modelo lo soporte y el permiso de Shizuku."
                        else ->
                            " El modo de paso no se pudo confirmar en este modelo."
                    }
                } else {
                    passMsg = " El modo de paso necesita Shizuku autorizado."
                }
            }
            _state.update {
                it.copy(
                    chargeLimitBusy = false,
                    chargeLimitMessage = msg + passMsg,
                    chargeLimitState = ChargeLimit.read(ctx)
                )
            }
        }
    }

    fun disableChargeLimit() {
        editPrefs { it.copy(chargeLimitOn = false, passThroughOn = false) }
        if (_state.value.chargeLimitBusy) return
        _state.update { it.copy(chargeLimitBusy = true, chargeLimitMessage = null) }
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val msg = ChargeLimit.disable(ctx)
            _state.update {
                it.copy(
                    chargeLimitBusy = false, chargeLimitMessage = msg,
                    chargeLimitState = ChargeLimit.read(ctx)
                )
            }
        }
    }

    /** Reporte mensual compartible en texto (2.2.0). */

    // ---- 2.4.0 ----
    fun setTravelProfile(on: Boolean) = editPrefs { it.copy(travelProfileOn = on) }
    fun setWifiLimit(on: Boolean, homeSsid: String, workSsid: String, homePct: Int, workPct: Int) =
        editPrefs {
            it.copy(
                wifiLimitOn = on, homeSsid = homeSsid.trim(), workSsid = workSsid.trim(),
                homeLimitPct = homePct.coerceIn(40, 100),
                workLimitPct = workPct.coerceIn(40, 100)
            )
        }
    fun setGameMode(on: Boolean) = editPrefs { it.copy(gameModeOn = on) }
    fun setCinemaMode(on: Boolean, limitPct: Int) =
        editPrefs { it.copy(cinemaModeOn = on, cinemaLimitPct = limitPct.coerceIn(40, 100)) }
    fun setSlowNight(on: Boolean) = editPrefs { it.copy(slowNightOn = on) }
    fun setCalibrationReminder(on: Boolean) =
        editPrefs { it.copy(calibrationReminderOn = on) }
    fun setSmartLowAlert(on: Boolean) = editPrefs { it.copy(smartLowAlertOn = on) }
    fun setCommunity(on: Boolean) = editPrefs { it.copy(communityOn = on) }
    fun setHealthGoal(pct: Int, date: Long) =
        editPrefs { it.copy(healthGoalPct = pct.coerceIn(50, 100), healthGoalDate = date) }

    fun fetchCommunity() {
        if (!_state.value.prefs.communityOn) {
            _state.update {
                it.copy(
                    communityText = "Activa la comunidad/estadísticas anónimas " +
                        "para comparar (apagada por defecto)."
                )
            }
            return
        }
        _state.update { it.copy(communityText = "Consultando estadísticas anónimas…") }
        viewModelScope.launch(Dispatchers.IO) {
            val text = Mods250.submitStatsNow(getApplication())
            _state.update { it.copy(communityText = text) }
        }
    }


    // ---- 2.5.0 Mods ----
    private var modsReconcileJob: Job? = null

    /**
     * Edita la configuración de Mods y reaplica lo guardado (con
     * freno). La pantalla se actualiza al instante con el cambio;
     * guardar y reconciliar van detrás (2.7.9: al soltar un slider
     * el valor ya es el nuevo, sin saltar de vuelta).
     */
    fun editMods(transform: (Prefs) -> Prefs) {
        prefsCache = transform(prefsCache)
        _state.update { it.copy(prefs = prefsCache) }
        viewModelScope.launch { runCatching { repo.prefsStore.update(transform) } }
        scheduleModsReconcile()
    }

    private fun scheduleModsReconcile() {
        modsReconcileJob?.cancel()
        modsReconcileJob = viewModelScope.launch(Dispatchers.IO) {
            delay(600)
            try {
                Mods250.reconcile(
                    getApplication(), Mods250.Trigger.MANUAL
                ).forEach {
                    com.baterion.app.data.AlertNotifier.show(getApplication(), it)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Un fallo de Mods no tumba la app (2.7.6).
            }
            loadModsInfo()
        }
    }

    /**
     * Foto Hz vigente o normalizada desde prefs + sistema. Es la
     * única fuente del chip y los 6 sliders.
     */
    private fun currentHzPhoto(): Hz250.HzPhoto =
        _state.value.hzPhoto ?: Hz250.normalizedPhoto(
            prefsCache, _state.value.modsHzState?.mode,
            _state.value.modsHzMonitor?.supportedIntHz ?: emptyList(),
            _state.value.modsHzMonitor?.panelMaxHz
        )

    /**
     * Pone [photo] en pantalla ya, la guarda serializada (una
     * escritura vieja nunca pisa a la nueva) y, si toca, reconcilia.
     */
    private fun publishHzPhoto(photo: Hz250.HzPhoto, reconcile: Boolean) {
        prefsCache = Hz250.withPhoto(prefsCache, photo)
        _state.update { it.copy(prefs = prefsCache, hzPhoto = photo) }
        val priorWrite = hzWriteJob
        hzWriteJob = viewModelScope.launch {
            priorWrite?.join()
            runCatching {
                repo.prefsStore.update { Hz250.withPhoto(it, photo) }
            }
        }
        if (reconcile) scheduleModsReconcile()
    }

    /**
     * Interruptor «Control de Hz» (2.8.0). Apagarlo NO borra los
     * rangos guardados: en prefs solo cambia el interruptor y la
     * foto de pantalla pasa a reflejar el modo real del sistema
     * con su preset, sin aplicar nada. Encenderlo vuelve a la
     * foto guardada (rangos personalizados incluidos) y el
     * reconcile la aplica.
     */
    fun setHzControl(on: Boolean) {
        val mon = _state.value.modsHzMonitor
        if (on) {
            val photo = Hz250.normalizedPhoto(
                prefsCache.copy(hzControlOn = true),
                _state.value.modsHzState?.mode,
                mon?.supportedIntHz ?: emptyList(), mon?.panelMaxHz
            )
            publishHzPhoto(photo, reconcile = true)
            return
        }
        prefsCache = prefsCache.copy(hzControlOn = false)
        val display = Hz250.normalizedPhoto(
            prefsCache, _state.value.modsHzState?.mode,
            mon?.supportedIntHz ?: emptyList(), mon?.panelMaxHz
        )
        _state.update { it.copy(prefs = prefsCache, hzPhoto = display) }
        val priorWrite = hzWriteJob
        hzWriteJob = viewModelScope.launch {
            priorWrite?.join()
            runCatching {
                repo.prefsStore.update { it.copy(hzControlOn = false) }
            }
        }
        scheduleModsReconcile()
    }

    /** Slider Hz al soltar: cambia la foto y guarda una vez. */
    fun editHzRange(context: Hz250.HzContext, isMin: Boolean, valueHz: Int) {
        val photo = Hz250.photoWithSlider(
            currentHzPhoto(), context, isMin, valueHz,
            _state.value.modsHzMonitor?.panelMaxHz
        )
        publishHzPhoto(photo, reconcile = true)
    }

    /**
     * RangeSlider doble al soltar (2.8.0): los dos extremos del
     * contexto a la vez, una sola escritura. Con el control
     * apagado no se guarda ni se aplica nada.
     */
    fun editHzRangePair(
        context: Hz250.HzContext, minHz: Int, maxHz: Int
    ) {
        val current = currentHzPhoto()
        if (!current.controlOn) return
        val photo = Hz250.photoWithRange(
            current, context, minHz, maxHz,
            _state.value.modsHzMonitor?.panelMaxHz
        )
        if (photo != current) publishHzPhoto(photo, reconcile = true)
    }

    /**
     * Lee el estado de Mods. Con [refreshHzPhoto] (al abrir Mods y
     * tras una acción que cambia Hz) la foto se normaliza desde
     * prefs + modo real del sistema (ver [Hz250.normalizedPhoto]):
     * control apagado refleja el sistema sin aplicar nada; control
     * encendido incoherente (Estándar con 120) corrige los rangos
     * guardados al preset. Durante un toque de modo no se toca.
     */
    fun loadModsInfo(refreshHzPhoto: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val hzState = runCatching { HzControl.readState(ctx) }.getOrNull()
            val hzMonitor = runCatching { HzControl.monitor(ctx) }.getOrNull()
            val batteryInfo = runCatching { Extras250.batterySystemInfo(ctx) }
                .getOrNull()
            val resolution = runCatching { Extras250.readResolution(ctx) }.getOrNull()
            val anim = runCatching { Extras250.readAnimationScales(ctx) }.getOrNull()
            val extra = runCatching { Extras250.readExtraBrightness(ctx) }.getOrNull()
            val radio = runCatching { RadioControl.readState(ctx) }.getOrNull()
            val applied = runCatching { Mods250.appliedMods(ctx) }.getOrNull()
            _state.update {
                it.copy(
                    modsHzState = hzState, modsHzMonitor = hzMonitor,
                    modsBatteryInfo = batteryInfo, modsResolution = resolution,
                    modsAnimState = anim, modsExtraBrightness = extra,
                    modsRadioState = radio, modsApplied = applied
                )
            }
            // Con el control encendido y foto ya en pantalla no se
            // repinta desde prefs al reabrir/refrescar: eso era
            // parte del parpadeo. Solo se refresca la foto con el
            // control apagado (reflejar el sistema) o sin foto.
            val keepPhoto = _state.value.hzPhoto?.controlOn == true
            if (refreshHzPhoto && hzModeJob?.isActive != true &&
                !keepPhoto
            ) {
                val photo = Hz250.normalizedPhoto(
                    prefsCache, hzState?.mode,
                    hzMonitor?.supportedIntHz ?: emptyList(),
                    hzMonitor?.panelMaxHz
                )
                if (photo.controlOn && !Hz250.matchesPhoto(prefsCache, photo)) {
                    // Corrección de lo guardado incoherente; no se
                    // aplica nada al sistema desde aquí.
                    publishHzPhoto(photo, reconcile = false)
                } else {
                    _state.update { it.copy(hzPhoto = photo) }
                }
            }
        }
    }

    // 2.7.6: una sola acción de Mods a la vez, reemplazable. Tocar
    // otro modo Hz cancela la aplicación anterior en vez de quedarse
    // «espera un momento» con modsBusy pegado; modsBusy se libera
    // siempre (finally) y solo la generación vigente escribe mensaje
    // o revierte preferencias.
    private var modsJob: Job? = null
    private var modsGeneration: Int = 0

    /** Acción de Mods con mensaje honesto y refresco de lecturas. */
    fun modsAction(block: suspend (android.content.Context) -> String) {
        if (_state.value.modsBusy) {
            _state.update {
                it.copy(modsMessage = "Espera un momento: se está " +
                    "aplicando el cambio anterior.")
            }
            return
        }
        val generation = ++modsGeneration
        _state.update { it.copy(modsBusy = true, modsMessage = null) }
        modsJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val ctx = getApplication<Application>()
                val msg = try {
                    block(ctx)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    "No se pudo completar: ${e.message ?: "error"}"
                }
                if (generation == modsGeneration) {
                    _state.update { it.copy(modsMessage = msg) }
                }
            } finally {
                if (generation == modsGeneration) {
                    _state.update { it.copy(modsBusy = false) }
                    loadModsInfo(refreshHzPhoto = true)
                }
            }
        }
    }

    /**
     * Tocar un modo Hz lo aplica de verdad (2.7.5) y la foto única
     * cambia en el mismo frame (2.7.9): chip + 6 sliders al preset,
     * sin capas que se pisen. Escritura al sistema: modo primero,
     * pausa y rango después (en [HzControl.applyMode]), con lectura
     * de vuelta. Si el modo sí cambió aunque el rango no se
     * confirme, el chip se queda en lo tocado, sin saltar de vuelta.
     * Solo si el modo no cambió se vuelve a la foto anterior (ya
     * normalizada, nunca Estándar con 120). Manda el último toque:
     * nunca se cancela una escritura a mitad, el siguiente se
     * encola. El monitor/reconcile se aparta durante el toque.
     */
    private var hzPendingMode: Hz250.HzMode? = null
    private var hzModeJob: Job? = null
    private var hzPreviousPhoto: Hz250.HzPhoto? = null
    private var hzTapGeneration: Int = 0
    private var hzWriteJob: Job? = null

    fun applyHzMode(mode: Hz250.HzMode) {
        // Tocar el modo ya activo (control encendido y sistema en
        // ese modo) no reescribe ni parpadea (2.8.0).
        if (hzModeJob?.isActive != true &&
            !Hz250.shouldApplyModeTap(
                currentHzPhoto(), _state.value.modsHzState?.mode, mode
            )
        ) return
        if (hzModeJob?.isActive != true) hzPreviousPhoto = currentHzPhoto()
        // El reconcile pendiente no pelea con el toque.
        modsReconcileJob?.cancel()
        runCatching { HzControl.noteManualHzApply(getApplication()) }
        val mon = _state.value.modsHzMonitor
        val photo = Hz250.photoFor(
            mode,
            Hz250.presetRanges(
                mode, mon?.supportedIntHz ?: emptyList(), mon?.panelMaxHz
            )
        )
        ++hzTapGeneration
        publishHzPhoto(photo, reconcile = false)
        _state.update { it.copy(modsBusy = true, modsMessage = null) }
        hzPendingMode = mode
        if (hzModeJob?.isActive == true) return
        hzModeJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val ctx = getApplication<Application>()
                val previous = hzPreviousPhoto
                while (true) {
                    val next = hzPendingMode ?: break
                    hzPendingMode = null
                    HzControl.noteManualHzApply(ctx)
                    val m = runCatching { HzControl.monitor(ctx) }.getOrNull()
                    val refined = Hz250.photoFor(
                        next,
                        Hz250.presetRanges(
                            next, m?.supportedIntHz ?: emptyList(),
                            m?.panelMaxHz ?: HzControl.panelMaxHz(ctx)
                        )
                    )
                    // Ajuste al panel real solo si sigue siendo el
                    // último toque; si ya tocó otro, ese manda.
                    if (hzPendingMode == null &&
                        _state.value.hzPhoto != refined
                    ) {
                        publishHzPhoto(refined, reconcile = false)
                    }
                    val result = try {
                        HzControl.applyMode(ctx, next)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        null
                    }
                    if (hzPendingMode != null) continue
                    when {
                        result?.applied == true ->
                            _state.update {
                                it.copy(modsMessage = result.message +
                                    " «Control de Hz» quedó activado para " +
                                    "mantenerlo.")
                            }
                        result?.after?.mode == next ->
                            // El modo sí cambió: sin rollback que
                            // salte el chip; se dice honesto.
                            _state.update {
                                it.copy(modsMessage =
                                    "Modo ${next.label} quedó puesto, pero " +
                                        "el rango no se confirmó del todo: " +
                                        "rango real " +
                                        Hz250.actualRangeText(result.after) +
                                        ".")
                            }
                        else -> {
                            if (previous != null) {
                                publishHzPhoto(previous, reconcile = false)
                            }
                            _state.update {
                                it.copy(modsMessage =
                                    (result?.message ?: "No se pudo aplicar " +
                                        "el modo ${next.label}.") +
                                        " No se marcó como aplicado: quedó " +
                                        "como estaba.")
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update {
                    it.copy(modsMessage = "No se pudo aplicar el modo: " +
                        "${e.message ?: "error"}. No se marcó como aplicado.")
                }
            } finally {
                _state.update { it.copy(modsBusy = false) }
                loadModsInfo()
            }
        }
    }

    /**
     * «Aplicar Hz ahora» aplica la foto de pantalla (modo + rango
     * normal que se ven), activando «Control de Hz» para que el
     * monitor no restaure los originales al instante.
     */
    fun applyHzNow() = modsAction { ctx ->
        HzControl.noteManualHzApply(ctx)
        val photo = currentHzPhoto().copy(controlOn = true)
        publishHzPhoto(photo, reconcile = false)
        val target = Hz250.HzTarget(
            photo.mode,
            Hz250.snapToSupported(
                photo.ranges.normal,
                HzControl.monitor(ctx).effectiveSupportedIntHz
            )
        )
        HzControl.applyTarget(ctx, target).message
    }

    /** Restaurar Hz originales apaga el control para que el
     *  monitor no los vuelva a aplicar al instante. */
    fun restoreHzOriginal() = modsAction { ctx ->
        HzControl.noteManualHzApply(ctx)
        publishHzPhoto(
            currentHzPhoto().copy(controlOn = false), reconcile = false
        )
        HzControl.restoreOriginal(ctx).message
    }

    fun setModsMaster(on: Boolean) = modsAction { Mods250.setMaster(it, on) }
    fun reloadModsProfiles() = modsAction { Mods250.reloadProfiles(it) }
    fun applyModsProfile(id: Profiles250.ProfileId) =
        modsAction { Mods250.applyProfileNow(it, id) }
    fun setModsUltra(on: Boolean) = modsAction { Mods250.setUltra(it, on) }
    fun setLimitTempDisabled(disabled: Boolean) =
        modsAction { Mods250.setLimitTempDisabled(it, disabled) }
    fun runBackupNow() = modsAction { Mods250.runBackupNow(it) }
    fun restoreBackup(uri: android.net.Uri) =
        modsAction { Mods250.restoreBackup(it, uri) }
    fun submitStatsNow() = modsAction { Mods250.submitStatsNow(it) }

    fun loadDozeWhitelist() {
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                DozeControl.readWhitelist(getApplication())
            }.getOrNull()
            _state.update { it.copy(modsDozeWhitelist = result) }
        }
    }

    fun loadDozeRecords() {
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                DozeControl.readRecentDozeRecords(getApplication())
            }.getOrNull()
            _state.update { it.copy(modsDozeRecords = result) }
        }
    }

    fun setDozeWhitelisted(pkg: String, add: Boolean) {
        // Secuenciado: primero cambia y luego relee la lista, para no
        // mostrar el estado anterior por una lectura en paralelo.
        modsAction { ctx ->
            val result = DozeControl.setWhitelisted(ctx, pkg, add)
            val refreshed = runCatching {
                DozeControl.readWhitelist(ctx)
            }.getOrNull()
            _state.update { it.copy(modsDozeWhitelist = refreshed) }
            result.message
        }
    }

    fun applyResolution(preset: ResolutionPreset) = modsAction { ctx ->
        val result = Extras250.applyResolutionPreset(ctx, preset)
        if (result.ok) {
            repo.prefsStore.update { it.copy(resolutionPreset = preset.name) }
        }
        result.message
    }

    // ---- 2.6.6 ----
    fun load266() {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val icons = runCatching {
                StatusBarIcons266Data.readState(ctx)
            }.getOrNull()
            val days = runCatching {
                Features266BData.dayHistory(ctx)
            }.getOrDefault(emptyList())
            _state.update {
                it.copy(icons266 = icons, dayHistory266 = days)
            }
        }
    }

    fun toggleIcon266(id: String, visible: Boolean) {
        val icon = StatusBarIcons266.Icon.fromName(id) ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val current = StatusBarIcons266.decodeSelection(
                prefsCache.statusBarIconsHidden
            ).toMutableSet()
            if (visible) current.remove(icon) else current.add(icon)
            val result = StatusBarIcons266Data.apply(ctx, current)
            if (result.confirmed) {
                repo.prefsStore.update {
                    it.copy(
                        statusBarIconsHidden =
                            StatusBarIcons266.encodeSelection(result.hiddenNow)
                    )
                }
            }
            _state.update {
                it.copy(
                    icons266 = runCatching {
                        StatusBarIcons266Data.readState(ctx)
                    }.getOrNull(),
                    icons266Message = result.message
                )
            }
        }
    }

    fun restoreIcons266() {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val result = StatusBarIcons266Data.restoreOriginal(ctx)
            if (result.confirmed) {
                repo.prefsStore.update {
                    it.copy(statusBarIconsHidden = "")
                }
            }
            _state.update {
                it.copy(
                    icons266 = runCatching {
                        StatusBarIcons266Data.readState(ctx)
                    }.getOrNull(),
                    icons266Message = result.message
                )
            }
        }
    }

    fun refreshWake266() {
        viewModelScope.launch(Dispatchers.IO) {
            val check = runCatching {
                Features266AData.checkWakeSuspects(getApplication())
            }.getOrNull()
            _state.update { it.copy(wake266 = check) }
        }
    }

    fun edit266(transform: (Prefs) -> Prefs) {
        viewModelScope.launch { repo.prefsStore.update(transform) }
    }

    fun travel266(on: Boolean, limitPct: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val prefs = prefsCache
            val result = if (on) {
                Features266BData.enableTravelOneTouch(
                    ctx,
                    Features266B.TravelOneTouchConfig(),
                    prefs.travel266State.ifBlank { null }
                ) { encoded ->
                    repo.prefsStore.update {
                        it.copy(travel266State = encoded ?: "")
                    }
                }
            } else {
                Features266BData.disableTravelOneTouch(
                    ctx, prefs.travel266State.ifBlank { null }
                ) { encoded ->
                    repo.prefsStore.update {
                        it.copy(travel266State = encoded ?: "")
                    }
                }
            }
            repo.prefsStore.update {
                it.copy(
                    travel266State = result.stateEncoded ?: "",
                    travel266LimitPct = limitPct
                )
            }
            _state.update {
                it.copy(features266Message = result.message)
            }
        }
    }

    fun startDrain266() {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val slot = if (prefsCache.drainBeforeMeasurement.isBlank()) {
                Features266B.DrainSlot.ANTES
            } else {
                Features266B.DrainSlot.DESPUES
            }
            val r = Features266BData.startGuidedNow(
                ctx, slot, Features266B.GuidedStep.entries.toSet()
            )
            if (r.state != null) {
                repo.prefsStore.update {
                    it.copy(
                        guidedDrainState =
                            Features266B.encodeGuidedState(r.state)
                    )
                }
            }
            _state.update { it.copy(features266Message = r.error ?: "Listo.") }
        }
    }

    fun finishDrain266() {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val guided = Features266B.decodeGuidedState(
                prefsCache.guidedDrainState
            ) ?: return@launch
            val r = Features266BData.finishGuidedNow(ctx, guided)
            repo.prefsStore.update { p ->
                var next = p.copy(guidedDrainState = "")
                val m = r.measurement
                if (m != null) {
                    next = if (m.slot == Features266B.DrainSlot.ANTES) {
                        next.copy(
                            drainBeforeMeasurement =
                                Features266B.encodeMeasurement(m)
                        )
                    } else {
                        next.copy(
                            drainAfterMeasurement =
                                Features266B.encodeMeasurement(m)
                        )
                    }
                }
                next
            }
            _state.update { it.copy(features266Message = r.error ?: "Listo.") }
        }
    }

    fun cancelDrain266() {
        viewModelScope.launch {
            repo.prefsStore.update { it.copy(guidedDrainState = "") }
            _state.update {
                it.copy(features266Message = "Prueba de drenaje cancelada.")
            }
        }
    }

    fun restoreResolution() = modsAction { ctx ->
        val report = Extras250.restoreResolution(ctx)
        if (report.complete) {
            repo.prefsStore.update { it.copy(resolutionPreset = "") }
            "Resolución restaurada a la original registrada."
        } else {
            "La resolución no se pudo restaurar del todo " +
                "(${report.failed} sin confirmar); reintenta con Shizuku activo."
        }
    }

    /** Exporta el historial a un archivo elegido por el usuario (SAF). */
    fun exportHistory(uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val ok = runCatching {
                val json = com.baterion.app.data.ExportImport.exportJson(
                    samplesCache, readingsCache, chargesCache, usesCache, nightsCache
                )
                ctx.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                } ?: error("sin salida")
                true
            }.getOrDefault(false)
            _state.update {
                it.copy(
                    featuresMessage = if (ok) "Historial exportado."
                    else "No se pudo exportar el historial."
                )
            }
        }
    }

    fun importHistory(uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val msg = runCatching {
                val text = ctx.contentResolver.openInputStream(uri)
                    ?.bufferedReader()?.readText() ?: error("sin entrada")
                val data = com.baterion.app.data.ExportImport.parseImport(text)
                    ?: error("formato")
                val dao = com.baterion.app.db.BaterionDb.get(ctx).dao()
                data.samples.forEach { runCatching { dao.insertSample(it) } }
                data.readings.forEach { dao.insertReading(it) }
                data.charges.forEach { dao.insertCharge(it) }
                data.uses.forEach { dao.insertUse(it) }
                data.nights.forEach { dao.insertNight(it) }
                "Historial importado: ${data.readings.size} lecturas, " +
                    "${data.nights.size} noches, ${data.charges.size} cargas."
            }.getOrElse { "Ese archivo no es un historial de Baterion válido." }
            _state.update { it.copy(featuresMessage = msg) }
            refresh()
        }
    }

    fun shareWarrantyPdf() {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val st = _state.value
            val night = st.nightReports.firstOrNull()
            val lines = listOf(
                "Teléfono" to (st.phone?.let { "${it.name} (${it.model})" } ?: "Sin dato"),
                "Android" to (st.phone?.androidVersion ?: "Sin dato"),
                "Nivel actual" to "${st.battery.level}%",
                "Salud real" to (st.health.realPercent?.let { Calc.fmt1(it) + "%" }
                    ?: "Sin medición firme"),
                "Capacidad real" to (st.health.realMah?.let { Calc.fmtInt(it) + " mAh" }
                    ?: "Sin medición firme"),
                "Capacidad original" to "${Calc.fmtInt(st.prefs.capacityMah)} mAh",
                "Ciclos contados" to Calc.fmt1(st.prefs.cyclesCounted),
                "Drenaje nocturno" to (night?.let { Calc.fmt1(it.perHour) + " %/h" }
                    ?: "Sin noche medida"),
                "Temperatura" to "${Calc.fmt1(st.battery.tempC)} °C"
            )
            val file = com.baterion.app.data.WarrantyPdf.create(
                ctx, lines, "Informe para garantía"
            )
            if (file == null) {
                _state.update { it.copy(featuresMessage = "No se pudo crear el PDF.") }
                return@launch
            }
            val uri = androidx.core.content.FileProvider.getUriForFile(
                ctx, ctx.packageName + ".fileprovider", file
            )
            val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
                ctx.startActivity(
                    android.content.Intent.createChooser(intent, "Compartir informe")
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    fun shareMonthlyReport() {
        val ctx = getApplication<Application>()
        val st = _state.value
        val monthAgo = System.currentTimeMillis() - 30L * 24 * 3600_000L
        val nights = st.nightReports.filter { it.start >= monthAgo }
        val avgNight = nights.map { it.perHour }.takeIf { it.isNotEmpty() }?.average()
        val text = buildString {
            appendLine("Reporte mensual Baterion")
            appendLine("Salud real: ${st.health.realPercent?.let { Calc.fmt1(it) + "%" } ?: "sin datos"}")
            appendLine(
                "Drenaje nocturno promedio: " +
                    (avgNight?.let { Calc.fmt1(it) + " %/h en ${nights.size} noches" }
                        ?: "sin noches registradas este mes")
            )
            st.cyclesOutlook?.let {
                appendLine("Ciclos contados: ${Calc.fmt1(it.cyclesCounted)}")
            }
            if (st.apps.isNotEmpty()) {
                appendLine("Apps que más gastaron (estimación por tiempo de uso):")
                st.apps.take(5).forEach {
                    appendLine("· ${it.label}: ${Calc.fmt1(it.estPercent)}% estimado")
                }
            }
            appendLine("Medido con Baterion · baterion.perezsystems.com")
        }
        AppActions.shareText(ctx, "Reporte mensual Baterion", text)
    }

    /** «Ahora no» en el banner: no notificar esta versión fuera de la app.
     *  Una versión distinta posterior sí volverá a avisar. */
    fun dismissUpdateNotification(versionCode: Int) {
        BaterionApp.pendingUpdateCode = 0
        viewModelScope.launch {
            repo.prefsStore.updateSession {
                if (versionCode > it.lastNotifiedUpdateCode)
                    it.copy(lastNotifiedUpdateCode = versionCode)
                else it
            }
        }
    }

    fun setMonitor(on: Boolean) {
        editPrefs { it.copy(monitorOn = on) }
        val ctx = getApplication<Application>()
        if (on) MonitorService.start(ctx) else MonitorService.stop(ctx)
    }

    fun startDrainTest() {
        val snap = _state.value.battery
        viewModelScope.launch {
            repo.prefsStore.updateSession {
                it.copy(
                    drainTestStart = System.currentTimeMillis(),
                    drainTestLevel = snap.level,
                    drainTestResult = -1.0, drainTestMinutes = 0
                )
            }
        }
    }

    fun finishDrainTest() {
        val snap = _state.value.battery
        val s = sessionCache
        if (s.drainTestStart == 0L) return
        val minutes = (System.currentTimeMillis() - s.drainTestStart) / 60000L
        val rate = Calc.perHour(s.drainTestLevel, snap.level, minutes)
        viewModelScope.launch {
            repo.prefsStore.updateSession {
                it.copy(
                    drainTestStart = 0L,
                    drainTestResult = rate ?: -1.0,
                    drainTestMinutes = minutes
                )
            }
        }
    }

    fun saveDrainBefore() {
        val rate = _state.value.drainTest.resultPerHour
            ?: _state.value.session?.drainOffPerHour ?: return
        editPrefs { it.copy(drainBeforePerHour = rate) }
    }

    fun saveDrainAfter() {
        val rate = _state.value.drainTest.resultPerHour
            ?: _state.value.session?.drainOffPerHour ?: return
        editPrefs { it.copy(drainAfterPerHour = rate) }
    }

    fun clearReadings() {
        viewModelScope.launch { repo.clearReadings() }
    }

    fun shareReport() {
        val ctx = getApplication<Application>()
        val st = _state.value
        val before = st.prefs.drainBeforePerHour
        val after = st.prefs.drainAfterPerHour
        val text = when {
            before != null && after != null ->
                "Mi teléfono drenaba ${Calc.fmt1(before)} %/h en reposo, " +
                    "ahora ${Calc.fmt1(after)} %/h. Medido con Baterion."
            st.session?.drainOffPerHour != null ->
                "El drenaje en reposo de mi teléfono es de " +
                    "${Calc.fmt1(st.session.drainOffPerHour)} %/h. Medido con Baterion."
            else -> "Estoy midiendo el drenaje en reposo de mi teléfono con Baterion."
        }
        val night = st.nightReports.firstOrNull()
        val drainRate = night?.perHour ?: st.session?.drainOffPerHour
        val shared = ReportImage.share(
            ctx,
            ReportData(
                level = st.battery.level,
                charging = st.battery.charging,
                healthPercent = st.health.realPercent,
                nightPerHour = night?.perHour,
                nightDrop = night?.let { (it.fromLevel - it.toLevel).coerceAtLeast(0) },
                drainOffPerHour = st.session?.drainOffPerHour,
                verdictLabel = Calc.drainVerdict(drainRate).label,
                dateText = Calc.fmtDay(System.currentTimeMillis())
            )
        )
        if (!shared) AppActions.shareText(ctx, "Reporte Baterion", text)
    }

    fun shareDiagnostic() {
        val ctx = getApplication<Application>()
        val st = _state.value
        val b = st.battery
        val text = buildString {
            appendLine("Diagnóstico Baterion")
            appendLine("Teléfono: ${st.phone?.model} · Android ${st.phone?.androidVersion} (SDK ${st.phone?.sdk})")
            appendLine("Nivel: ${b.level}% · ${b.status} · ${b.plugged}")
            appendLine("Salud real: ${st.health.realPercent?.let { Calc.fmt1(it) + "%" } ?: "sin datos"}")
            appendLine("Temperatura: ${Calc.fmt1(b.tempC)} °C · Voltaje: ${Calc.fmt2(b.voltageV)} V")
            appendLine("Drenaje en reposo: ${st.session?.drainOffPerHour?.let { Calc.fmt1(it) + " %/h" } ?: "sin medición"}")
            appendLine("Solo datos de batería y del teléfono, nada personal.")
        }
        AppActions.shareText(ctx, "Diagnóstico Baterion", text)
    }
}
