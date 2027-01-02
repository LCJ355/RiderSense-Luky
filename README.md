# RiderSense-Luky 1.10

Aplicación Android para registrar y analizar la conducción en moto con un sensor inercial WT901 por Bluetooth LE o con los sensores del teléfono, usando el GPS del móvil para velocidad y recorrido.

- **Repositorio:** https://github.com/LCJ355/RiderSense-Luky
- **Descargas y actualizaciones:** https://github.com/LCJ355/RiderSense-Luky/releases
- **Manual de instalación, uso y configuración (PDF):** [APKs/Manual-RiderSense-Luky.pdf](APKs/Manual-RiderSense-Luky.pdf)

## Descargar e instalar

1. Descarga el APK más reciente (`RiderSense-Luky-V-1.10.apk`) desde la página de releases.
2. Requisitos: Android 11 (API 30) o superior; GPS activado; Bluetooth LE solo si usas el WT901.
3. Instala el APK permitiendo "Instalar apps desconocidas" si Android lo pide.
4. Las actualizaciones se pueden comprobar desde la app en **INFORMACIÓN > Buscar actualización**.

## Funciones principales

- **Inicio:** medidor de inclinación (roll) con pitch vertical (marcador animado y refresco a ~15 Hz; con la fuente Teléfono los sensores se leen a 50 Hz), marcas de máximos/mínimos, brújula magnética (la aguja roja apunta al rumbo: al girar a la derecha la aguja gira a la derecha y los grados aumentan, con N=0°, E=90°, S=180° y O=270°), velocidad GPS, cambio manual de fuente de sensor (WT901 BLE o teléfono) y grabación con cronómetro.
- **Sensor:** nivelador a 0°, conexión BLE con el WT901 (al volver de los sensores del teléfono reintenta automáticamente con el último sensor hasta dos veces, se puede cancelar y avisa si no responde) y edición de sus parámetros: frecuencia (10/20/50 Hz), 9/6 ejes y datos emitidos (aceleración, giroscopio, ángulos, magnetómetro). Con la fuente Teléfono se elige la **postura del móvil** (plano con el borde superior al frente o hacia ti, paisaje izquierda/derecha o vertical con la pantalla al rider o al frente) y se remapean los ejes a los de la moto para que el PITCH sea siempre el cabeceo y el roll la inclinación lateral; con el teléfono el signo del PITCH se invierte para que suba cuando el móvil se inclina hacia arriba (el WT901 conserva su convención); la actitud (pitch y roll) del teléfono se calcula con la gravedad (sensor de gravedad del sistema o acelerómetro, filtrada) para que no arrastre el sesgo de los vectores de rotación del móvil, y el rumbo de la brújula con el vector de rotación completo; la nivelación a 0° se guarda por separado para el WT901 y para el teléfono.
- **Rutas:** lista con selección múltiple, analizar, borrar, compartir CSV, exportar ZIP, importar CSV (pide confirmación al recibirlo desde otra app, valida que sea una ruta de RiderSense y limita el tamaño a 50 MB y el total a 300 rutas), comparar (2–3 rutas en un diálogo propio con tabla y gráficas superpuestas) y borrar todas.
- **Grabación:** servicio en primer plano que sigue grabando con la pantalla apagada; guarda CSV con GPS e IMU. Las muestras IMU se formatean y escriben en un hilo dedicado (sin Broadcast de alta frecuencia). La grabación se detiene si se cierra la app con Atrás o se retira la tarea, porque el IMU depende de la pantalla activa. Solo se aceptan fixes GPS con precisión de hasta 30 m y recientes; si el GPS cesa, la velocidad vuelve a «—» en unos 5 s.
- **Ver:** gráficas en vivo a 20 Hz en ventanas de 15/30/60 s, o tabla de lecturas en modo texto. Por defecto muestra Inclinación (Roll y Pitch, ±90°, con líneas de la inclinación máxima del rider), Velocidad GPS (con máximo de la ventana), Aceleración lateral (`tan(roll)`, siempre que haya inclinación) y Vibración (RMS de los últimos 500 ms, con línea del umbral configurado); «Elegir gráficas» permite activar también Acelerómetro (módulo) y Giroscopio (eje Z) y recuerda la selección. Botón «Pausar/Reanudar», eje de tiempo relativo («-30 s … ahora»), arrastre horizontal y pellizco para revisar hasta 125 s de historial, y doble toque para volver al directo. Cada tarjeta muestra el valor actual por serie y un aviso si no hay sensor o señal GPS.
- **Análisis:** nota orientativa 0–100, perfil, bloques (suavidad, curvas e inclinación, velocidad y ritmo, vibración), eventos, resumen y avisos de fiabilidad.
- **Gráficas de la ruta:** Inclinación (Roll y Pitch, sombreado de curvas), Velocidad (límite y marcas de acelerada/frenada), A. lateral, Vibración e Incl. vs Vel. en doble eje. Cursor de lectura, eje de tiempo, estadísticas ventana/ruta, zoom, presets, mini-mapa, doble toque, salto entre eventos y vista ampliada.
- **Comparativa:** tabla de notas y **gráficas superpuestas** por tiempo, distancia o lugar (GPS a menos de 45 m), con trazado de las rutas y porcentaje de coincidencia. Disponible desde Análisis y, de forma independiente, desde Rutas.
- **Compartir:** gráfica actual como PNG, rutas CSV (directamente desde su archivo, sin duplicarlas en caché) o ZIP, y manual PDF en la carpeta `APKs`.

## Privacidad

Sin cuentas, publicidad ni servidores propios. Rutas y ajustes se guardan solo en el móvil; Internet se usa únicamente para comprobar actualizaciones en GitHub y abrir enlaces.

## Estructura del proyecto

- `app/`: aplicación Android (Kotlin, UI programática).
- `APKs/`: APK de la versión actual y manual PDF.
- `docs/manual/`: capturas usadas por el generador del manual.
- `tools/generate_manual.py`: regenera `APKs/Manual-RiderSense-Luky.pdf` (requiere `reportlab` y `pillow`).
- `keystore/` y `keystore.properties`: keystore local de firma y sus credenciales (no se suben al repositorio).

## Compilar

Con JDK 17, Gradle 8.9 y Android SDK 35:

```powershell
gradle :app:assembleDebug
gradle :app:assembleRelease
python tools/generate_manual.py
```

Para firmar el APK de release, crea `keystore.properties` en la raíz (ignorado por Git) con `storeFile`, `storePassword`, `keyAlias` y `keyPassword`, o define las variables de entorno `RIDERSENSE_STORE_PASSWORD`, `RIDERSENSE_KEY_ALIAS` y `RIDERSENSE_KEY_PASSWORD`. El release usa R8 y reduce recursos (`isMinifyEnabled` e `isShrinkResources`). Sin credenciales, `assembleRelease` genera un APK sin firmar.

## Nota de seguridad

La nota y el perfil son orientativos: no son un peritaje ni un consejo de seguridad. No aumentes la inclinación para mejorar la nota y no manipules el móvil mientras conduces.
