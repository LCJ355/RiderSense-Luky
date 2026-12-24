# RiderSense-Luky 1.1

Código y actualizaciones en GitHub: https://github.com/LCJ355/RiderSense-Luky/releases

Primera base Android instalable para registrar telemetría de conducción con un sensor WitMotion compatible y el GPS del móvil.

## Requisitos

- Android 11 (API 30) o superior.
- Sensor WT9011DCL-BT50 encendido y con Bluetooth habilitado.
- Ubicación/GPS activados para grabar recorridos.
- JDK 17, Gradle 8.9 y Android SDK Platform 35 (instalados en este portátil dentro del perfil de usuario). Android Studio es opcional.

## Compilar

Desde esta carpeta ejecuta `gradle assembleDebug`. El APK de depuración firmado para pruebas se genera en `app/build/outputs/apk/debug/app-debug.apk`. También puedes abrir el proyecto en Android Studio si lo instalas más adelante.

## Funciones incluidas

- Escaneo BLE con perfil del WT9011DCL-BT50 confirmado en el material oficial: servicio FFE5, notificación FFE4 y canal de escritura FFE9. Los nombres de familia publicados por WitMotion son WT901BLE67/WT901BLE68.
- Decodificación de tramas WitMotion: las tramas estándar de 11 bytes y el paquete compuesto `0x55 0x61` de 20 bytes sin checksum (aceleración + giroscopio + ángulos, con los ejes X/Y del WT9011DCL-BT50 normalizados). También se leen voltaje, magnetómetro, temperatura, puertos, barómetro/altura y cuaterniones cuando el sensor los emite. Los tipos GPS genéricos no se atribuyen a este modelo; si aparecieran se conservan en hexadecimal.
- Tres pantallas dentro de la misma actividad, para no cortar el enlace Bluetooth al navegar:
  - **Inicio**: medidor animado de inclinación (roll), tarjetas de velocidad GPS, posición, aceleración y giroscopio, panel plegable de datos avanzados del sensor y últimas sesiones. Tocar una sesión (o *Analizar ›*) abre su análisis; *Exportar* y *Borrar* siguen siendo botones aparte. En la cabecera están la píldora **Ver** y el botón circular de **Configuración**, con un punto de estado del sensor (gris sin sensor, ámbar buscando/conectando, lima activo, rojo error). Si no hay sensor activo aparece un aviso discreto que lleva a Configuración.
  - **Ver** (lecturas en vivo): selector *Gráficas | Texto*. En Gráficas se eligen ventanas de 15, 30 o 60 s y se muestran cuatro series temporales: inclinación roll/pitch (±60°), velocidad GPS, aceleración X/Y/Z y giroscopio X/Y/Z. En Texto se ve una tabla monoespaciada con todas las lecturas. Las muestras se toman cada 200 ms solo mientras la pantalla está visible.
  - **Configuración**: tarjeta del sensor inercial (estado, dispositivo, RX, conectar/cambiar sensor, desconectar), interruptores de *Reconexión automática* (recuerda el último sensor y reconecta al abrir la app) y *Solo sensores WitMotion* (oculta otros dispositivos BLE; avisa si el filtro deja la lista vacía), tarjeta de GPS del teléfono (permiso, ubicación del sistema, último fix e interruptor *GPS en vivo sin grabar* solo en primer plano), resumen de almacenamiento con borrado de todas las sesiones, sección **Evaluación** con deslizadores de umbrales (acelerada y frenada bruscas, inclinación alta, velocidad mínima para inclinación, cambio brusco de inclinación, límite de velocidad y vibración alta) con botón *Restablecer valores*, y sección *Acerca de*.
  - **Análisis** (al tocar una sesión guardada): analiza el CSV en segundo plano y muestra una nota orientativa 0–100 con perfil cualitativo (*Muy suave*, *Equilibrado*, *Deportivo*, *Agresivo*), cuatro bloques ponderados (suavidad 30 %, curvas e inclinación 30 %, velocidad y ritmo 20 %, vibración y estabilidad 20 %) con barra y puntos restados, resumen de duración, distancia, velocidades e inclinación, lista cronológica de eventos con sus puntos (al tocar uno se resalta su marca en la gráfica), gráficas de la sesión completa (inclinación, velocidad, aceleración lateral y vibración) con marcadores de eventos, comparativa opcional con hasta 3 sesiones más (solo se marcan como mejor/peor las notas; velocidad e inclinación se muestran sin valorar) y avisos de fiabilidad si faltan datos GPS o del sensor. Los bloques sin datos suficientes se excluyen y su peso se reparte entre los disponibles; la calidad de los datos nunca resta nota. Compatible con CSV de 35 columnas antiguos.
- El botón atrás del sistema vuelve a Inicio desde Ver, Configuración o Análisis.
- Selector de dispositivos ordenado por nombre WitMotion e intensidad de señal.
- Barra inferior fija con cronómetro de grabación y botón Iniciar/Detener siempre accesible desde cualquier pantalla.
- Grabación GPS en servicio en primer plano, incluso con la pantalla apagada. La notificación incluye una acción **Detener**.
- Sesiones CSV locales con exportación mediante el selector de documentos de Android y borrado individual o masivo (con confirmación y sin borrar nunca el CSV de la grabación en curso). El borrado masivo está en Configuración.
- Cada fila del CSV guarda `timestamp_ms` (hora del sistema) y `elapsed_realtime_ms` (reloj monotónico del arranque), de modo que un ajuste de hora a mitad de ruta no desordena las series. Los campos con comas, comillas o saltos de línea se escapan entre comillas.
- Si el proceso muere durante una ruta, al reabrir la app se limpia la marca de grabación huérfana en lugar de dejar la interfaz bloqueada.

## Ajustes recomendados del sensor

El manual indica una tasa inicial habitual de 10 Hz y salida predeterminada de aceleración, velocidad angular, ángulos y magnetómetro. La salida adicional se selecciona desde la app oficial WitMotion, en la configuración de contenido: tiempo, puertos, barómetro y cuaternión, cuando el hardware/firmware los soporte. RiderSense no cambia ajustes persistentes del sensor automáticamente. Si se sube mucho la frecuencia, hay que reducir canales: el fabricante limita 200 Hz a tres magnitudes y advierte que el caudal BLE puede bajar la tasa efectiva.

El WT9011DCL-BT50 no proporciona posición GPS integrada según la documentación consultada. RiderSense usa exclusivamente el GPS del móvil para registrar posición, velocidad y ruta.

## Validación pendiente con el dispositivo real

La documentación y la app oficial identifican el WT9011DCL como WT901BLE67/WT901BLE68 y documentan el perfil BLE FFE5/FFE4/FFE9; la app usa FFE4 para notificaciones. El parser cubre el protocolo binario estándar y conserva tramas originales. Aun así, hay que comprobar en el sensor real el nombre anunciado, que las notificaciones estén habilitadas y qué tipos opcionales emite. El GPS utilizado es el del teléfono. La nota de conducción es orientativa (no es un peritaje ni un consejo de seguridad) y depende del montaje, calibración e interferencias magnéticas; el GPS a 1 Hz solo detecta aceleradas y frenadas sostenidas de al menos 1 s. Conviene calibrar los umbrales de vibración e inclinación con rutas reales.

La aplicación está pensada para revisar datos después de la ruta. No manipules el móvil mientras conduces.
