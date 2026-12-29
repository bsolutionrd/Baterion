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
(dentro y fuera de la app), descargar la actualización que aceptes
dentro de la propia app y, solo si activas la comunidad/estadísticas
anónimas (apagadas por defecto), enviar modelo + drenaje nocturno +
salud + banda de Hz + límite de carga sin identificadores.

## Rangos Hz visibles y apps gastonas encontrables (2.8.1)

Corregido lo de la captura en 2.8.0: tocabas «Ajustar rangos» y el
botón pasaba a «Ocultar rangos» sin verse ningún rango, porque los
rangos abrían en una tarjeta separada **después de todo el historial
de Hz**, fuera de pantalla. Ahora el botón dice «Mostrar rangos» /
«Ocultar rangos» y los rangos se despliegan **justo debajo del
botón**, dentro de la misma tarjeta Hz.

Y lo de desactivar apps que consumen mucho en segundo plano hasta
que se calmen (y reactivarlas solas cuando ya no consumen o al
abrirlas) ahora se encuentra fácil: se llama **«Apps gastonas en
segundo plano»**, con tarjeta de acceso directo arriba en
**Drenaje → Resumen** (estado Activado/Apagado y botón «Ver y
ajustar» que baja a su tarjeta completa), tarjeta visible en
**Ajustes** con acceso directo a Drenaje y ese mismo nombre en el
buscador de Ajustes. El mecanismo no cambia: revisión cada 30 min,
umbrales tuyos, restricción de fondo verificada con Shizuku (sin
Shizuku solo avisa), lista blanca, registro y reactivación
automática tras el tiempo de calma. La tarjeta muestra texto corto,
estado actual (última revisión, próxima revisión y restringidas
ahora con nombres), botón «Revisar ahora» y la lista con las
restringidas primero, con «Reactivar»/«Permitir siempre» visibles.

## Hz simple: un modo, un resumen, rangos aparte (2.8.0)

La pantalla de Hz se simplificó tras el video en 2.7.9 (chips y
sliders mezclados, parpadeo y etiquetas duplicadas): la causa de
fondo era la presentación, no solo el estado — 6 sliders sueltos
(mínimo y máximo de cada contexto) cuya pista se encogía a 60 Hz
en Estándar y volvía a 120 en Adaptable/Alto, reescalándose todos
de golpe en cada toque, con etiquetas repetidas. Ahora hay un
**segmented Estándar/Adaptable/Alto con un solo activo siempre**,
un **resumen de 3 líneas** (Normal, Ahorro y Batería baja, p. ej.
60–120 Hz) y los rangos en una **tarjeta separada con un
RangeSlider doble por contexto**, de pista fija al máximo del
panel. Presets: Estándar 60 fijo, Adaptable 60–panel y Alto panel
fijo. Tocar el modo ya activo no reescribe nada; manda el último
toque, el monitor no pelea y con «Control de Hz» apagado la
pantalla refleja el sistema sin aplicar nada (los rangos guardados
no se borran). El mecanismo sigue siendo el Samsung documentado
por la comunidad (`secure refresh_rate_mode` 0/1/2 y `system
peak_refresh_rate`/`min_refresh_rate` vía Shizuku, modo primero,
pausa y rango después, con lectura de vuelta honesta),
implementación propia sin código, diseño ni textos de terceros.
El menú de abajo y todas las funciones quedan igual.

## Hz coherentes al abrir Mods (2.7.9)

Corregido lo del video en 2.7.8: al abrir Mods se veía el chip
**Estándar** naranja con el sistema en Adaptable 0–120, «Control de
Hz» apagado y Normal mínimo en 120, y al tocar modos había parpadeo,
dos chips naranjas a la vez y sliders/etiquetas mezclados. La causa
eran tres capas de estado que se pisaban (preferencias guardadas,
estado optimista y estado local de cada slider) sobre preferencias
incoherentes heredadas. Ahora hay **una sola foto** (modo + rangos):
chip y los 6 sliders salen solo de ahí, el chip no lleva ripple
(solo uno se ve activo) y cada slider se controla desde la foto,
guardando una vez al soltar. Al abrir Mods, si el control está
apagado la foto refleja el modo real del sistema con su preset sin
aplicar nada; si está encendido y lo guardado es incoherente
(Estándar con sliders a 120), los rangos se corrigen al preset.
Nunca se muestra Estándar con sliders a 120.

Sobre GalaxyMaxHzPub: ese repositorio **no publica código fuente ni
licencia** (solo README, recursos y licencias de terceros), así que
no se copió código, diseño ni textos. Baterion usa el mecanismo
Samsung documentado por la comunidad —`secure refresh_rate_mode`
0/1/2 y `system peak_refresh_rate`/`min_refresh_rate` con
`WRITE_SECURE_SETTINGS` vía Shizuku— con rangos por contexto
(normal, ahorro y batería baja), implementación propia.

## Chip y sliders Hz al instante (2.7.8)

Al tocar Estándar/Adaptable/Alto, el chip y todos los sliders (normal, ahorro y batería baja, mínimo y máximo) cambian en el mismo frame al preset. El estado optimista manda hasta que DataStore confirma esos valores, así ninguna lectura vieja lo revierte unos segundos (en 2.7.7 Estándar dejaba los sliders en 120 unos 2 s). Cada slider tiene identidad propia: ya no se mezclan etiquetas al desplazar. Un solo estado estable sin parpadeo: manda el último toque, las escrituras viejas no pisan al nuevo y Estándar no salta solo a Alto.

## Hz como en Samsung, sin salirse (2.7.7)

Samsung reescribe `peak/min_refresh_rate` al cambiar `refresh_rate_mode`, así que el modo se escribe primero y el rango del preset después (Estándar 60 fijo, Adaptable 60–120, Alto 120 fijo). Confirmación por lectura de vuelta de modo y tope, mostrando el rango real. Tocar otro modo encola el último sin cancelar la escritura en curso y la UI muestra el preset al instante.

## Hz sin quedarse pegados y deslizar más ligero (2.7.6)

En **Estándar**, Android recorta la lista de Hz del panel a 60
(10, 24, 30, 48, 60) aunque la pantalla sea de 120; Baterion
ajustaba **Alto** y **Adaptable** a esa lista recortada y caían a
60, con los sliders incoherentes y sin confirmación del sistema.
Ahora recuerda el **máximo real del panel** (nunca baja): Alto es
120 fijo y Adaptable 60–120, los sliders comparten el mismo tope
real y se guardan una vez al soltar. Aplicar un modo es directo,
sin cadena de shells de Shizuku de 15 s por escritura, con tope
total de 8 s y lectura de vuelta honesta; tocar otro modo
cancela/reemplaza el anterior, el monitor se aparta unos segundos
tras el toque y no reintenta en bucle lo rechazado. Al deslizar
entre menús ya no se precarga la pantalla vecina ni se desenfoca
cada tarjeta; el menú inferior queda igual.

## Hz que sí cambian y Básica respetada (2.7.5)

**Modos Hz:** tocar Estándar, Adaptable o Alto en Mods ahora lo aplica
de verdad, como en Samsung: **Estándar 60 Hz fijo, Adaptable 60–120 Hz
y Alto 120 Hz fijo** (ajustado a los Hz reales de tu panel). Los
sliders se actualizan solos —en Estándar también ahorro y batería
baja quedan en 60—, «Control de Hz» se activa para que el monitor no
lo revierta al instante y el cambio solo se marca aplicado si el
sistema lo confirma al leer de vuelta; si Samsung lo rechaza, la app
lo dice y queda como estaba. Después puedes bajar ahorro o batería
baja con los sliders. Un perfil, ultra ahorro, Hz por app, AOD o la
protección térmica activos pueden mandar encima cuando les toque.

**Protección de batería:** si en Samsung pones **Básica**, Baterion la
respeta y no vuelve a poner **Máxima** solo. Con «Limitar carga»
apagado el monitor no reaplica Máxima; las funciones que activaste
explícitamente y siguen activas (horarios múltiples, límite por
Wi-Fi, cine, inalámbrico, carga completa a tu hora, perfiles/ultra)
pueden aplicar su límite mientras estén activas, pero tampoco pisan
Básica. Solo un toque tuyo en Baterion («Aplicar límite», activar un
perfil/ultra o la pausa por calor mientras dura) pone Máxima encima,
y al terminar la pausa por calor o salir del perfil/ultra vuelve la
protección que había, Básica incluida. Un límite de 100% ya no se
escribe como «Máxima 100»: es cargar completo.

**Vigilante de apps gastonas (también 2.7.5, en Drenaje):** si lo
activas, Baterion revisa cada 30 min qué apps llevan mucho tiempo en
segundo plano o en pantalla en 24 h (umbrales configurables;
estimación por tiempo de uso, no mAh exactos) y te avisa. Con
Shizuku restringe su fondo de verdad (reposo profundo de Android +
fondo ignorado por appops) y lo verifica por lectura de vuelta; sin
Shizuku solo avisa y te guía a los ajustes de Samsung. Nunca toca
apps del sistema, mensajería/llamadas/alarma/teclado/inicio, tu
lista blanca ni la app que estás usando, y enchufado solo avisa.
Todo queda en un registro con botón para reactivar cada app y para
permitirla siempre. Y no queda dormida para siempre: si la abres se
reactiva al momento, y si pasa tu tiempo de calma configurable
(12 h por defecto) y ya no consume, se reactiva sola restaurando
su estado anterior, con aviso y registro.

## Modo de paso manual y deslizar entre menús (2.7.4)

El umbral del modo de paso es **manual**: Baterion no lo iguala al
límite ni lo cambia solo. Omitir la batería significa que la energía
del cargador va al teléfono y **no entra a la batería**, por eso no
puede cargar a la vez: al llegar a tu umbral empieza a omitir, el %
se queda ahí y no sube más, para cuidar la batería. Si lo pones en
50%, se queda en 50%; si quieres cargar hasta 85% y ahí omitir, pon
el umbral en 85% tú mismo. La app solo avisa si el umbral queda por
debajo de tu límite (se quedará en el umbral, sin llegar al límite)
o por encima (la carga se detiene en el límite y nunca llegaría al
umbral). Por debajo del umbral el bypass queda apagado
(`pass_through=0`) y carga normal —también en juego/cine—; solo se
activa al llegar al umbral enchufado, y el monitor reacciona a los
cambios de nivel, no solo al enchufar. La pausa por calor sigue
pausando a propósito por protección térmica. «Activo» solo se afirma
con la lectura de vuelta del sistema en 1 y en el umbral o sobre él.
Requiere cargador **USB-PD PPS de 25 W o más** y un modelo que lo
soporte (el «Pause USB PD» de Samsung).

Además, ahora puedes **deslizar a izquierda y derecha** para pasar
entre Salud / Cargando / Drenaje / Uso / Ajustes, con el menú
inferior flotante sincronizado (tocar el menú mueve la página y
deslizar actualiza el menú). El scroll vertical, las pestañas
internas y los sliders horizontales siguen funcionando: al tocar un
slider, el deslizar de pestañas se bloquea hasta soltarlo.

## Diseño claro (2.7.2)

Igual que la vista previa aprobada, pantalla por pantalla: Salud abre con
lo principal (anillo de nivel, a qué hora se acaba y drenaje en reposo) y
después la salud en un número grande verde con su pastilla
«Muy bien», la barra 0–100% y la rejilla capacidad/ciclos/temperatura/ahora
mismo; Carga tiene pestañas Ahora / Historial (energía que entra o sale en
grande, límite simple e historial tocable con gráfica de máximos y CSV);
Drenaje, Resumen / Apps / Sueño profundo con el %/h en grande y la barra de
sueño; Uso, Resumen / Apps / Sueño profundo tipo pastilla con la batería
usada en grande; y Ajustes, buscador que filtra y grupos Avisos / Sueño
profundo / Pantalla y apariencia / Datos, con el aviso fijo en vivo
configurable y su vista previa. Cada tarjeta: un número grande, una frase de
qué significa y si está bien o mal. El menú inferior flotante de cristal con
la pastilla naranja es el mismo de siempre y **ninguna función se quitó**:
todo el detalle anterior vive en «Ver más» de cada pantalla.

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
- Anillo de nivel (verde hasta el 21%, rojo del 20% al 1%) y «¿a qué hora
  se me acaba?» con el ritmo real desde la desconexión (sin datos
  suficientes, lo dice en vez de inventar la hora).
- Modo viaje: eliges la hora objetivo, estima con tu uso típico si llegas
  y sugiere qué apagar, abriendo el ajuste exacto.
- Puntuación de cuidado con su desglose (cargar al 100%, tiempo al 100%,
  calor…), historial de salud mes a mes (lecturas firmes de carga completa
  separadas de las estimadas/inmediatas), última carga completa y consejos.

### Cargando

- Potencia en vatios en vivo: lo que la batería está recibiendo ahora mismo.
- Tiempo restante para llegar al 100% a este ritmo y gráfica de corriente.
- Datos eléctricos: corriente, voltaje, carga actual en mAh y temperatura.
- Prueba de cargador y cable para descubrir qué pieza es la lenta, detector
  de cargador malo comparado con tus cargas anteriores de este teléfono
  (lento o caliente; sin historial, lo dice) e historial de cargas con la
  capacidad estimada en cada una.
- **Limitar carga a tu gusto** (40–100%) y **modo de paso (omitir
  batería: se alimenta del cargador, el % se queda quieto a propósito;
  USB-PD PPS 25 W+, umbral recortado al límite activo)** con el
  limitador integrado de Samsung vía Shizuku, reaplicado
  solo si Samsung lo reinicia. Horario del límite (noche/día), límite
  según cargador (rápida/lenta), suspender la carga por calor con
  reanudación automática al enfriar, aviso «desconecta ya» con sonido
  fuerte, historial de límites con ciclos no cargados (estimación) y
  **carga completa a tu hora**: protege en el límite y sube al objetivo
  justo antes de despertar.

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
- Consumo nocturno automático con resumen de la mañana (una vez por noche,
  al primer desbloqueo o a la hora que elijas: cuánto bajó, %/h y veredicto).
- Alerta de drenaje anormal: pantalla apagada y más de 1,5 %/h sostenido,
  con la app sospechosa según su tiempo en segundo plano (estimación
  etiquetada), una vez por episodio y desactivable.
- Reporte compartible como imagen con el logo de Baterion: drenaje, salud
  real y veredicto.

### Uso

- Desde que desconectaste: batería usada, curva de nivel y tiempo de pantalla.
- Ritmos de consumo con pantalla encendida y apagada, en %/hora.
- Qué gastó tu batería por app y sistema (estimación, ver «Honestidad»).
- Apps olvidadas con costo: 30+ días sin uso, tamaño que ocupan y
  desinstalar directo (las del sistema, sin botón).
- Wakelocks reales con Shizuku (sin root) si está activo y autorizado; si
  no, explicación honesta y sección vacía, nunca nombres inventados.
- Tiempo de pantalla por carga completa, apps sin uso, prueba de capacidad por
  descarga completa y prueba de autonomía.

### Ajustes

- **Buscador (2.6.4)** arriba de Ajustes: escribe sin acentos
  («limite», «hz», «iconos», «respaldo»…) y toca un resultado para ir
  directo a esa tarjeta de Ajustes, a Mods, al tutorial o a la
  pestaña donde vive la función.
- Temas: blanco, gris oscuro frío, negro AMOLED neutro y Liquid Glass
  (cristal esmerilado con blur), radio único de 8 y Roboto Flex.
- Monitor de batería con notificación permanente y registro horario de nivel.
- Alertas de carga completa y de temperatura; resumen de la mañana con hora
  configurable y alerta de drenaje anormal, ambas desactivables.
- **Mods (2.5.0)**, desde Ajustes: interruptor maestro que restaura
  todo a original, control de Hz (modo, rangos normal/ahorro/batería
  baja, Hz por app, AOD con Hz bajos, protección térmica, monitor e
  historial de Hz), ahorro/sincronización con pantalla apagada, doze
  rápido con lista blanca y registros, horarios múltiples de límite
  (precedencia viaje > Wi-Fi > cine > lenta > horario múltiple >
  resto), reactivar límite al desconectar, aviso al cargar, info de
  batería del sistema, animaciones, actividades redimensionables,
  brillo extra, velocidad de red en la notificación, resolución
  QHD+/FHD+/HD+ con confirmación y reversión, perfiles completos
  Casa/Trabajo/Juego/Viaje editables con perfil por hora y por app
  (app > hora > manual), radios datos/5G/Wi-Fi/Bluetooth/NFC con
  pantalla apagada o al dormir restaurando el estado previo, ultra
  ahorro propio reversible, brillo por temperatura, aviso de app
  gastando datos de noche, respaldo automático local (SAF) y
  estadísticas anónimas opt-in. Todo apagado por defecto salvo el
  interruptor maestro; lo que el teléfono no expone se declara, no
  se inventa.
- Modo avanzado opcional (wakelocks reales con Shizuku), dos widgets en
  cristal (completo y de carga: límite vigente, modo de paso y tiempo
  hasta el límite), tiles de ajustes rápidos para límite y modo de paso,
  detector de cable malo, resumen semanal e información completa de
  batería y teléfono.

## Cómo empezar

1. **Descarga el APK** de la última versión desde la sección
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
- **Sin cuentas y sin anuncios**: el permiso `INTERNET` solo se usa para
  comprobar si hay una versión nueva en la web oficial, descargar la
  actualización que aceptes y, **solo si activas la comunidad/
  estadísticas anónimas** (apagadas por defecto, mismo interruptor),
  enviar modelo + drenaje nocturno + salud + banda de Hz + límite de
  carga sin identificadores para comparar con tu mismo modelo
  (panel de agregados en baterion.perezsystems.com/estadisticas.php).
  El servidor guarda solo agregados por modelo, así que un aporte no
  se puede borrar después. Sin activarla, tus datos no salen del
  teléfono. El respaldo automático es un archivo local que eliges
  tú (SAF), sin servidor.
- El **modo avanzado es opcional**: con Shizuku activo y autorizado se leen
  los wakelocks reales de `dumpsys`, sin root, y se puede **limitar la carga
  a tu gusto** (40–100%) y usar el **modo de paso (omitir batería)**
  escribiendo el limitador integrado de Samsung, con lectura de vuelta para
  confirmar. Sin Shizuku, la app lo dice claramente, solo avisa al llegar al
  límite y no inventa datos.
- Historial de drenaje por noche, sospechosa de anoche (estimación por
  tiempo de uso), alerta de app nueva drenando, tiempo estimado hasta tu
  límite según tu cargador, modo bolsillo, aviso de calor al cargar,
  ciclos con fecha estimada de bajar del 80% y reporte mensual
  compartible. El nivel del reloj no se muestra porque Android no lo deja
  leer sin app compañera.
- **2.6.6**: fuera «Batería en la barra» (no funcionaba en Samsung
  moderno; al actualizar se restaura el original guardado si una
  versión anterior cambió claves). Diez funciones nuevas en Ajustes:
  ocultar iconos del sistema de la barra (alarma, NFC, Bluetooth…,
  vía Shizuku con original/restaurar; la marca puede ignorar alguno),
  No molestar al cargar de noche con horario y restauración al
  desconectar, alerta de apps que despiertan mucho (wakelocks reales
  o estimación etiquetada), historial de carga por día con gráfica,
  aviso de cargador lento contra tu mejor carga, widget salud+límite
  (pantalla de inicio; Android no permite widgets de bloqueo en la
  mayoría), copia automática SAF verificada leyéndola de vuelta,
  prueba guiada de drenaje antes/después, aviso si la salud baja
  rápido en un mes y modo viaje de un toque reversible.
- **2.6.0**: tutorial completo por temas (primera instalación y
  guardado en Ajustes) y 20 funciones: presets de un toque, despertador
  inteligente, aviso de olvido, modo avión nocturno, no molestar por
  batería, carga por Wi-Fi, comparación con ayer, cargador inestable,
  temperatura al cargar, widget grande de la noche, tendencia de salud
  al 80%, señales de batería dañada, bolsillo mejorado, Qi propio,
  estadísticas por cargador, ahorro por app, notificación configurable,
  historial de límites por noche, autonomía antes/después y accesos
  bloqueo/AOD.
- **2.5.0**: pantalla Mods completa (ver Ajustes): Hz, doze, horarios
  múltiples de límite, perfiles, radios, ultra ahorro, extras,
  respaldo automático local y estadísticas anónimas opt-in, con
  interruptor maestro que restaura todo a original.
- **2.4.0**: ahorro del límite en meses de vida extra estimados, perfil
  viaje (roaming a 100%), límite por Wi-Fi conocido, cargador degradado,
  salud real en la notificación, modo juego y modo cine con modo de paso,
  temperatura por día, «¿me alcanza para el día?», exportar/importar tu
  historial, atajos y Rutinas, aviso de batería baja por ritmo, consumo
  por hora, ranking semanal, quién despertó el teléfono anoche, carga
  lenta nocturna (límite bajo: Samsung no deja bajar vatios desde una app),
  calibración mensual, comparar cargadores, aviso de puerto sucio, widget
  de drenaje, costo estimado del AOD, datos móviles contra Wi-Fi, brillo
  contra consumo, historial de versiones, modo técnico, alerta de caída
  rápida de salud, meta de salud, informe para garantía en PDF, pregunta
  por voz sin escucha permanente y comunidad anónima opt-in.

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
