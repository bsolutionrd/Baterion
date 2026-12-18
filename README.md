# Baterion

**Tu batería, bajo control.** Baterion mide la salud real de tu batería, detecta el
drenaje en reposo (el problema de One UI 9 en Galaxy S24/S25 que vacía el teléfono
con la pantalla apagada) y te guía paso a paso a corregirlo con los ajustes exactos
de Samsung, con medición antes y después.

Hecho por [Perez Systems](https://perezsystems.com) · Descarga: https://baterion.perezsystems.com

## Qué hace

- **Salud**: salud real en % y mAh (contador de carga al 100% contra la capacidad
  original), cómo se mide con nivel de confianza, comparación con lo que muestra
  Ajustes, puntuación de cuidado, tiempo al 100%, historial y 50 consejos.
- **Cargando**: potencia en vatios en vivo, gráfica de corriente, prueba de
  cargador y cable e historial de cargas con capacidad estimada por carga.
- **Drenaje** (la estrella): medición de %/hora con la pantalla apagada con
  veredicto claro, suspensión profunda estimada, checklist guiado que abre el
  ajuste exacto de Samsung (suspensión profunda, Always On Display, escaneo
  Wi-Fi/Bluetooth, caché de One UI Home, reinicio automático), antes/después
  guardado, reporte compartible y consumo nocturno automático con resumen matutino.
- **Uso**: desde que se desconectó, tiempo de pantalla por carga, qué gastó tu
  batería por app, apps sin uso, prueba de capacidad por descarga completa y
  prueba de autonomía.
- **Ajustes**: temas (blanco, gris oscuro frío, negro AMOLED), monitor con
  notificación permanente, alertas de carga y temperatura, modo avanzado
  opcional, widget e información completa de batería y teléfono.

## Honestidad ante todo

- Android **no** expone el consumo exacto por app a las apps normales. Todo
  consumo por app en Baterion es una **estimación basada en tiempo de uso** y se
  etiqueta como tal. Nunca pedimos el permiso de sistema `BATTERY_STATS`.
- Ninguna app puede arreglar un bug de firmware de Samsung ni poner apps en
  suspensión profunda de un toque. Baterion mide, te lleva al ajuste exacto y
  comprueba si el drenaje bajó.
- Los wakelocks y el consumo real por app solo aparecen con el **modo avanzado**
  (permiso único vía Wireless Debugging o Shizuku). Sin eso, la app lo dice y no
  inventa datos.
- **Sin cuentas, sin anuncios y sin internet**: la app no declara el permiso
  `INTERNET`. Todo se guarda localmente en tu teléfono.

## Tecnología

Kotlin + Jetpack Compose, paquete `com.baterion.app`, minSdk 26, targetSdk 35.
Datos reales con `BatteryManager` y `UsageStatsManager` (Acceso de uso concedido
por ti). Persistencia Room + DataStore. Monitor en primer plano con notificación
visible y worker horario de registro de nivel.

## Compilar

Cada push a `main` compila el APK debug en GitHub Actions y lo deja como
artifact `Baterion-debug`. En local: `./gradlew :app:assembleDebug`
(requiere generar el wrapper una vez con `gradle wrapper`).
