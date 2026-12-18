package com.baterion.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.baterion.app.service.MonitorService
import com.baterion.app.ui.screens.AjustesScreen
import com.baterion.app.ui.screens.CargandoScreen
import com.baterion.app.ui.screens.DrenajeScreen
import com.baterion.app.ui.screens.SaludScreen
import com.baterion.app.ui.screens.UsoScreen
import com.baterion.app.ui.theme.AmoledPalette
import com.baterion.app.ui.theme.BaterionTheme
import com.baterion.app.ui.theme.BlancoPalette
import com.baterion.app.ui.theme.GrisFrioPalette
import com.baterion.app.ui.theme.LocalPalette
import com.baterion.app.ui.theme.ThemeMode
import com.baterion.app.viewmodel.MainViewModel
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        MonitorService.startIfEnabled(this)
        setContent { BaterionRoot() }
    }
}

private data class Tab(val label: String, val icon: ImageVector)

@Composable
fun BaterionRoot(vm: MainViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val palette = when (state.prefs.themeMode) {
        ThemeMode.SISTEMA -> if (systemDark) GrisFrioPalette else BlancoPalette
        ThemeMode.BLANCO -> BlancoPalette
        ThemeMode.GRIS_FRIO -> GrisFrioPalette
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
        val tabs = listOf(
            Tab("Salud", Icons.Filled.Favorite),
            Tab("Cargando", Icons.Filled.Bolt),
            Tab("Drenaje", Icons.Filled.TrendingDown),
            Tab("Uso", Icons.Filled.Schedule),
            Tab("Ajustes", Icons.Filled.Settings)
        )
        Box(Modifier.fillMaxSize().background(p.background)) {
            when (tab) {
                0 -> SaludScreen(state, vm)
                1 -> CargandoScreen(state, vm)
                2 -> DrenajeScreen(state, vm)
                3 -> UsoScreen(state, vm)
                else -> AjustesScreen(state, vm)
            }
            // Barra inferior flotante, activo solo en naranja.
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(p.surface)
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                tabs.forEachIndexed { index, t ->
                    val active = index == tab
                    Column(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) p.primarySoft else p.surface)
                            .clickable { tab = index }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            t.icon, contentDescription = t.label,
                            tint = if (active) p.primary else p.textSecondary
                        )
                        Text(
                            t.label, fontSize = 11.sp,
                            color = if (active) p.primary else p.textSecondary,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        }
    }
}
