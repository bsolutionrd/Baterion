<p align="center">
  <img src="assets/logo.png" alt="Logo de Baterion" width="140">
</p>

<h1 align="center">Baterion</h1>

<p align="center"><strong>Tu batería, bajo control.</strong></p>

<p align="center">
  <a href="https://baterion.perezsystems.com"><img src="https://img.shields.io/badge/Web_oficial-baterion.perezsystems.com-F97316?style=for-the-badge&logo=googlechrome&logoColor=white" alt="Web oficial de Baterion"></a>
  <a href="https://github.com/bsolutionrd/Baterion/releases/latest"><img src="https://img.shields.io/badge/Descargar-APK-F97316?style=for-the-badge&logo=android&logoColor=white" alt="Descargar Baterion"></a>
  <a href="https://github.com/bsolutionrd/Baterion/releases"><img src="https://img.shields.io/github/downloads/bsolutionrd/Baterion/total?style=for-the-badge&label=Descargas&color=F59E0B&logo=github&logoColor=white" alt="Descargas de Baterion"></a>
  <a href="https://github.com/sponsors/bsolutionrd"><img src="https://img.shields.io/badge/Donar-GitHub_Sponsors-F59E0B?style=for-the-badge&logo=githubsponsors&logoColor=white" alt="Donar al proyecto"></a>
</p>

Baterion mide la salud real de tu batería y, sobre todo, **detecta el drenaje
en reposo de tu teléfono**: ese consumo que lo vacía con la pantalla apagada,
aunque no lo estés usando. Te dice cuánto estás perdiendo por hora, te da un
veredicto claro, te guía paso a paso por los ajustes exactos de Samsung que lo
corrigen y comprueba con una medición antes/después si el drenaje bajó de
verdad.

Sin cuentas y sin anuncios: todo se mide y se guarda en tu teléfono. La
única conexión es comprobar si hay una versión nueva en la web oficial
(dentro y fuera de la app) y descargar la actualización que aceptes,
dentro de la propia app; no se envía ningún dato de tu teléfono.

## Capturas

| Salud | Cargando | Drenaje | Uso |
| :---: | :---: | :---: | :---: |
| <img src="assets/salud.png" alt="Pantalla de Salud de Baterion" width="200"> | <img src="assets/cargando.png" alt="Pantalla de Cargando de Baterion" width="200"> | <img src="assets/drenaje.png" alt="Pantalla de Drenaje de Baterion" width="200"> | <img src="assets/uso.png" alt="Pantalla de Uso de Baterion" width="200"> |

*Vistas del diseño aprobado de la app, con datos reales de un Galaxy S25+
(salud, drenaje y uso); la vista de carga ilustra la medición en vivo. No son
fotografías del teléfono.*

## Funciones por pestaña

### Salud

- Salud real en % y mAh: contador de carga al 100% comparado con la capacidad
  original de tu batería, con nivel de confianza de la medición.
- Comparación con el porcentaje que muestra Ajustes de Samsung.
- Anillo de nivel (verde hasta el 21%, rojo del 20% al 1%) y estimación de
  hasta qué hora te dura la carga.
- Puntuación de cuidado con su desglose (cargar al 100%, tiempo al 100%,
  calor…), historial de salud, última carga completa y consejos de cuidado.

### Cargando

- Potencia en vatios en vivo: lo que la batería está recibiendo ahora mismo.
- Tiempo restante para llegar al 100% a este ritmo y gráfica de corriente.
- Datos eléctricos: corriente, voltaje, carga actual en mAh y temperatura.
- Prueba de cargador y cable para descubrir qué pieza es la lenta, e historial
  de cargas con la capacidad estimada en cada una.

### Drenaje ⭐

La función estrella, pensada para detectar el drenaje en reposo de tu
teléfono:

- Medición de **%/hora con la pantalla apagada**, con veredicto claro:
  normal, atención o problema.
- Suspensión profunda estimada: si tu teléfono no duerme, aquí lo ves.
- **Checklist guiado de Samsung** que abre el ajuste exacto: suspensión
  profunda de apps, Always On Display en «tocar para mostrar», escaneo Wi-Fi y
  Bluetooth, caché de One UI Home y reinicio automático.
- Medición **antes/después** guardada, para comprobar que la corrección
  funcionó, y reporte compartible.
- Consumo nocturno automático con resumen al despertar.

### Uso

- Desde que desconectaste: batería usada, curva de nivel y tiempo de pantalla.
- Ritmos de consumo con pantalla encendida y apagada, en %/hora.
- Qué gastó tu batería por app y sistema (estimación, ver «Honestidad»).
- Tiempo de pantalla por carga completa, apps sin uso, prueba de capacidad por
  descarga completa y prueba de autonomía.

### Ajustes

- Temas: blanco, gris oscuro frío y negro AMOLED, con superficies sólidas.
- Monitor de batería con notificación permanente y registro horario de nivel.
- Alertas de carga completa y de temperatura.
- Modo avanzado opcional, widget para la pantalla de inicio e información
  completa de batería y teléfono.

## Cómo empezar

1. **Descarga el APK** de la versión 2.0.0 desde la sección
   [Releases](https://github.com/bsolutionrd/Baterion/releases) de este
   repositorio (también desde la [web oficial](https://baterion.perezsystems.com)).
2. **Instálalo.** Como viene de fuera de Google Play, Android puede pedirte
   permitir la instalación desde tu navegador o gestor de archivos. Si además
   aparece el aviso de **configuración restringida** al intentar dar un
   permiso, ve a *Ajustes → Aplicaciones → Baterion*, toca el menú de tres
   puntos y elige **Permitir configuración restringida**; después vuelve a
   Baterion y concede el permiso.
3. **Da el Acceso de uso** cuando la app lo pida (*Ajustes → Acceso especial →
   Acceso de uso → Baterion*). Sin ese permiso Android no deja ver el tiempo
   de uso por app y varias mediciones no se pueden calcular.
4. **Carga al 100% una vez** para que Baterion guarde la primera medición firme
   de salud real.
5. Para el drenaje, deja el teléfono sin cargar una noche y revisa la pestaña
   **Drenaje** al despertar: ahí estará tu %/hora en reposo y el checklist.

## Honestidad ante todo

- Android **no** expone el consumo exacto por app a las aplicaciones normales.
  Todo consumo por app en Baterion es una **estimación basada en tiempo de
  uso** y se etiqueta como tal dentro de la app. Nunca pedimos el permiso de
  sistema `BATTERY_STATS`.
- Ninguna app puede arreglar un fallo de firmware de Samsung ni poner apps en
  suspensión profunda de un toque. Baterion mide, te lleva al ajuste exacto y
  comprueba si el drenaje bajó; el cambio lo haces tú en Ajustes.
- **Sin internet, sin cuentas y sin anuncios**: la app no declara el permiso
  `INTERNET`. Tus datos no salen del teléfono.
- El **modo avanzado es opcional**: solo con él (permiso único vía Wireless
  Debugging o Shizuku) aparecen los wakelocks y el consumo real por app. Sin
  activarlo, la app lo dice claramente y no inventa datos.

## Compilar desde el código

Baterion está hecho en Kotlin con Jetpack Compose. Necesitas Android Studio o
el SDK de Android con un JDK compatible con el proyecto.

```bash
git clone https://github.com/bsolutionrd/Baterion.git
cd Baterion
gradle wrapper          # solo la primera vez: genera el wrapper de Gradle
./gradlew :app:assembleDebug
```

El APK de depuración queda en `app/build/outputs/apk/debug/`.

Para una compilación de publicación:

```bash
./gradlew :app:assembleRelease
```

La firma de publicación es **propia y queda fuera del repositorio**: crea tu
keystore y un archivo `keystore.properties` en la raíz del proyecto (no se
sube a Git) con `storeFile`, `storePassword`, `keyAlias` y `keyPassword`.
Sin ese archivo, el APK de publicación se genera sin firmar.

## Donar

Baterion es gratuito y sin anuncios. Si te ayudó a recuperar tu batería,
puedes apoyar el proyecto en
[github.com/sponsors/bsolutionrd](https://github.com/sponsors/bsolutionrd).

---

<p align="center">
  Desarrollado por <a href="https://perezsystems.com">Perez Systems</a> ·
  <a href="https://baterion.perezsystems.com">baterion.perezsystems.com</a>
</p>
