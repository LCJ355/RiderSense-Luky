# -*- coding: utf-8 -*-
"""
Genera el manual de instalación, uso y configuración de RiderSense-Luky en PDF.

Uso (desde la raíz del repositorio):
    python tools/generate_manual.py

Salida:
    APKs/Manual-RiderSense-Luky.pdf
"""
import os

from PIL import Image as PILImage
from reportlab.lib import colors
from reportlab.lib.enums import TA_CENTER, TA_JUSTIFY, TA_LEFT
from reportlab.lib.pagesizes import A4
from reportlab.lib.styles import ParagraphStyle
from reportlab.lib.units import cm
from reportlab.platypus import (
    BaseDocTemplate,
    Frame,
    Image,
    KeepTogether,
    NextPageTemplate,
    PageBreak,
    PageTemplate,
    Paragraph,
    Spacer,
    Table,
    TableStyle,
)
from reportlab.platypus.tableofcontents import TableOfContents

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
IMG_DIR = os.path.join(ROOT, "docs", "manual")
OUTPUT = os.path.join(ROOT, "APKs", "Manual-RiderSense-Luky.pdf")

ORANGE = colors.HexColor("#F4511E")
DARK = colors.HexColor("#12161A")
TEXT = colors.HexColor("#1F2933")
SLATE = colors.HexColor("#44515C")
MUTED = colors.HexColor("#5F6B75")
LINE = colors.HexColor("#D8DEE3")
LIGHT = colors.HexColor("#F4F6F8")
SOFT_ORANGE = colors.HexColor("#FFF1EA")
LIME_DARK = colors.HexColor("#5C7A12")

PAGE_W, PAGE_H = A4
MARGIN_X = 1.9 * cm
MARGIN_TOP = 2.1 * cm
MARGIN_BOTTOM = 1.9 * cm


def build_styles():
    return {
        "Body": ParagraphStyle(
            "Body", fontName="Helvetica", fontSize=9.6, leading=14.2, textColor=TEXT,
            alignment=TA_JUSTIFY, spaceAfter=5.5,
        ),
        "Bullet": ParagraphStyle(
            "Bullet", fontName="Helvetica", fontSize=9.5, leading=13.8, textColor=TEXT,
            alignment=TA_LEFT, leftIndent=12, bulletIndent=2, spaceAfter=2.8,
        ),
        "H1": ParagraphStyle(
            "H1", fontName="Helvetica-Bold", fontSize=16.5, leading=20, textColor=ORANGE,
            spaceBefore=8, spaceAfter=8, keepWithNext=True,
        ),
        "TOCTitle": ParagraphStyle(
            "TOCTitle", fontName="Helvetica-Bold", fontSize=16.5, leading=20, textColor=ORANGE,
            spaceBefore=8, spaceAfter=8, keepWithNext=True,
        ),
        "H2": ParagraphStyle(
            "H2", fontName="Helvetica-Bold", fontSize=11.5, leading=15, textColor=DARK,
            spaceBefore=9, spaceAfter=4, keepWithNext=True,
        ),
        "Caption": ParagraphStyle(
            "Caption", fontName="Helvetica-Oblique", fontSize=8, leading=10.5, textColor=MUTED,
            alignment=TA_CENTER, spaceBefore=3, spaceAfter=11,
        ),
        "Note": ParagraphStyle(
            "Note", fontName="Helvetica", fontSize=9, leading=13, textColor=colors.HexColor("#7A3A1D"),
            backColor=SOFT_ORANGE, borderColor=colors.HexColor("#F7C4AC"), borderWidth=0.5, borderPadding=7,
            spaceBefore=4, spaceAfter=9, alignment=TA_LEFT,
        ),
        "TableCell": ParagraphStyle(
            "TableCell", fontName="Helvetica", fontSize=8.5, leading=11.4, textColor=TEXT,
        ),
        "TableHead": ParagraphStyle(
            "TableHead", fontName="Helvetica-Bold", fontSize=8.5, leading=11.2, textColor=colors.white,
        ),
        "CoverTitle": ParagraphStyle(
            "CoverTitle", fontName="Helvetica-Bold", fontSize=34, leading=38, textColor=DARK, spaceAfter=4,
        ),
        "CoverSub": ParagraphStyle(
            "CoverSub", fontName="Helvetica-Bold", fontSize=16.5, leading=21, textColor=ORANGE, spaceAfter=10,
        ),
        "CoverText": ParagraphStyle(
            "CoverText", fontName="Helvetica", fontSize=10.5, leading=16, textColor=SLATE, alignment=TA_LEFT,
        ),
        "CoverInfo": ParagraphStyle(
            "CoverInfo", fontName="Helvetica", fontSize=9.5, leading=13.5, textColor=TEXT, alignment=TA_LEFT,
        ),
    }


STYLES = build_styles()


def P(text, style="Body"):
    return Paragraph(text, STYLES[style])


def B(text):
    return Paragraph(text, STYLES["Bullet"], bulletText="\u2022")


def bullets(items):
    return [B(item) for item in items]


def cell(text, header=False):
    return Paragraph(text, STYLES["TableHead"] if header else STYLES["TableCell"])


def make_table(headers, rows, col_widths):
    data = [[cell(h, header=True) for h in headers]]
    for row in rows:
        data.append([cell(c) if not isinstance(c, Paragraph) else c for c in row])
    table = Table(data, colWidths=col_widths, repeatRows=1, hAlign="LEFT")
    commands = [
        ("BACKGROUND", (0, 0), (-1, 0), ORANGE),
        ("VALIGN", (0, 0), (-1, -1), "TOP"),
        ("TOPPADDING", (0, 0), (-1, -1), 4),
        ("BOTTOMPADDING", (0, 0), (-1, -1), 4),
        ("LEFTPADDING", (0, 0), (-1, -1), 5.5),
        ("RIGHTPADDING", (0, 0), (-1, -1), 5.5),
        ("LINEBELOW", (0, 0), (-1, -1), 0.4, LINE),
        ("BOX", (0, 0), (-1, -1), 0.5, LINE),
    ]
    for r in range(1, len(data)):
        if r % 2 == 0:
            commands.append(("BACKGROUND", (0, r), (-1, r), LIGHT))
    table.setStyle(TableStyle(commands))
    return table


def figure(filename, width_cm, caption):
    path = os.path.join(IMG_DIR, filename)
    with PILImage.open(path) as image:
        source_w, source_h = image.size
    width = width_cm * cm
    height = width * source_h / source_w
    return KeepTogether([
        Image(path, width=width, height=height),
        Paragraph(caption, STYLES["Caption"]),
    ])


class ManualDoc(BaseDocTemplate):
    def __init__(self, filename, **kwargs):
        super().__init__(
            filename,
            pagesize=A4,
            leftMargin=MARGIN_X,
            rightMargin=MARGIN_X,
            topMargin=MARGIN_TOP,
            bottomMargin=MARGIN_BOTTOM,
            title="RiderSense-Luky - Manual de instalación, uso y configuración (V-1.10)",
            author="RiderSense-Luky",
            subject="Manual de usuario",
            **kwargs,
        )
        body_frame = Frame(self.leftMargin, self.bottomMargin, self.width, self.height, id="body")
        cover_frame = Frame(self.leftMargin, self.bottomMargin, self.width, self.height, id="cover")
        self.addPageTemplates([
            PageTemplate(id="cover", frames=[cover_frame], onPage=self.draw_cover),
            PageTemplate(id="body", frames=[body_frame], onPage=self.draw_body),
        ])

    def draw_cover(self, canv, doc):
        canv.saveState()
        canv.setFillColor(ORANGE)
        canv.rect(0, PAGE_H - 6.4 * cm, PAGE_W, 6.4 * cm, fill=1, stroke=0)
        canv.setFillColor(DARK)
        canv.rect(0, 0, PAGE_W, 1.15 * cm, fill=1, stroke=0)
        canv.setFillColor(colors.white)
        canv.setFont("Helvetica-Bold", 16)
        canv.drawString(MARGIN_X, PAGE_H - 1.85 * cm, "RIDER SENSE \u00b7 LUKY")
        canv.setFont("Helvetica", 9.5)
        canv.drawString(MARGIN_X, PAGE_H - 2.35 * cm, "TELEMETR\u00cdA Y AN\u00c1LISIS DE CONDUCCI\u00d3N PARA MOTO")
        canv.setFont("Helvetica-Bold", 9)
        canv.drawRightString(PAGE_W - MARGIN_X, PAGE_H - 1.85 * cm, "MANUAL DE USUARIO")
        canv.setFont("Helvetica", 9)
        canv.drawRightString(PAGE_W - MARGIN_X, PAGE_H - 2.35 * cm, "V-1.10")
        canv.restoreState()

    def draw_body(self, canv, doc):
        canv.saveState()
        canv.setStrokeColor(LINE)
        canv.setLineWidth(0.5)
        canv.line(doc.leftMargin, PAGE_H - 1.3 * cm, PAGE_W - doc.rightMargin, PAGE_H - 1.3 * cm)
        canv.line(doc.leftMargin, 1.2 * cm, PAGE_W - doc.rightMargin, 1.2 * cm)
        canv.setFont("Helvetica-Bold", 7.5)
        canv.setFillColor(ORANGE)
        canv.drawString(doc.leftMargin, PAGE_H - 1.08 * cm, "RIDERSENSE-LUKY")
        canv.setFont("Helvetica", 7.5)
        canv.setFillColor(MUTED)
        canv.drawRightString(
            PAGE_W - doc.rightMargin, PAGE_H - 1.08 * cm,
            "Manual de instalaci\u00f3n, uso y configuraci\u00f3n \u00b7 V-1.10",
        )
        canv.setFont("Helvetica", 7.5)
        canv.drawString(doc.leftMargin, 0.78 * cm, "github.com/LCJ355/RiderSense-Luky")
        canv.drawRightString(PAGE_W - doc.rightMargin, 0.78 * cm, "P\u00e1gina %d" % max(1, doc.page - 1))
        canv.restoreState()

    def afterFlowable(self, flowable):
        if isinstance(flowable, Paragraph):
            style = flowable.style.name
            if style == "H1":
                self.notify("TOCEntry", (0, flowable.getPlainText(), self.page))
            elif style == "H2":
                self.notify("TOCEntry", (1, flowable.getPlainText(), self.page))


def build_story():
    story = []

    # ------------------------------------------------------------------ Portada
    story.append(Spacer(1, 7.4 * cm))
    story.append(P("RiderSense-Luky", "CoverTitle"))
    story.append(P("Manual de instalaci\u00f3n, uso y configuraci\u00f3n", "CoverSub"))
    story.append(P(
        "Aplicaci\u00f3n Android para registrar y analizar la conducci\u00f3n en moto: inclinaci\u00f3n, "
        "br\u00fajula, velocidad GPS, sensor inercial WT901 por Bluetooth o sensores del tel\u00e9fono, "
        "grabaci\u00f3n de rutas, an\u00e1lisis con gr\u00e1ficas interactivas, comparativa geogr\u00e1fica "
        "y actualizaciones desde GitHub.",
        "CoverText",
    ))
    story.append(Spacer(1, 0.9 * cm))
    cover_info = Table(
        [[P("<b>Versi\u00f3n de la aplicaci\u00f3n</b><br/>RiderSense-Luky 1.10 (V-1.10)", "CoverInfo"),
          P("<b>Requisitos</b><br/>Android 11 o superior, GPS y Bluetooth LE (opcional WT901)", "CoverInfo")],
         [P("<b>Repositorio</b><br/>github.com/LCJ355/RiderSense-Luky", "CoverInfo"),
          P("<b>Descargas y actualizaciones</b><br/>github.com/LCJ355/RiderSense-Luky/releases", "CoverInfo")]],
        colWidths=[8.6 * cm, 8.6 * cm],
    )
    cover_info.setStyle(TableStyle([
        ("BACKGROUND", (0, 0), (-1, -1), LIGHT),
        ("BOX", (0, 0), (-1, -1), 0.5, LINE),
        ("INNERGRID", (0, 0), (-1, -1), 0.4, LINE),
        ("VALIGN", (0, 0), (-1, -1), "TOP"),
        ("TOPPADDING", (0, 0), (-1, -1), 8),
        ("BOTTOMPADDING", (0, 0), (-1, -1), 8),
        ("LEFTPADDING", (0, 0), (-1, -1), 9),
    ]))
    story.append(cover_info)
    story.append(Spacer(1, 0.6 * cm))
    story.append(P(
        "La nota de conducci\u00f3n es orientativa y no constituye un peritaje ni un consejo de seguridad. "
        "No manipules el m\u00f3vil mientras conduces.",
        "Caption",
    ))
    story.append(NextPageTemplate("body"))
    story.append(PageBreak())

    # ------------------------------------------------------------------ \u00cdndice
    story.append(P("Contenido", "TOCTitle"))
    toc = TableOfContents()
    toc.levelStyles = [
        ParagraphStyle(name="TOC1", fontName="Helvetica-Bold", fontSize=10, leading=15.5,
                       textColor=DARK, leftIndent=0, firstLineIndent=0),
        ParagraphStyle(name="TOC2", fontName="Helvetica", fontSize=9, leading=12.5,
                       textColor=SLATE, leftIndent=14, firstLineIndent=0),
    ]
    story.append(toc)
    story.append(PageBreak())

    # ------------------------------------------------------------------ 1. Presentaci\u00f3n
    story.append(P("1. Presentaci\u00f3n", "H1"))
    story.append(P(
        "RiderSense-Luky convierte el m\u00f3vil en un registrador y analizador de telemetr\u00eda para moto. "
        "Muestra en tiempo real la inclinaci\u00f3n (roll y pitch), el rumbo magn\u00e9tico y la velocidad GPS; "
        "graba cada ruta en un archivo CSV local y despu\u00e9s la eval\u00faa con una nota orientativa, eventos "
        "detectados y gr\u00e1ficas interactivas. No necesita cuentas, publicidad ni servidores propios.",
    ))
    story.append(P("1.1 Fuentes de datos", "H2"))
    story.append(P(
        "La app usa dos fuentes de movimiento seleccionables manualmente: un sensor inercial "
        "<b>WT901 (WitMotion) por Bluetooth LE</b> o los <b>sensores del tel\u00e9fono</b> "
        "(vector de rotaci\u00f3n, aceler\u00f3metro y giroscopio). La velocidad, la posici\u00f3n y la distancia "
        "proceden siempre del <b>GPS del tel\u00e9fono</b>. El cambio de fuente es expl\u00edcito: la app "
        "nunca salta de una a otra por su cuenta.",
    ))
    story.append(P("1.2 Novedades de la versión 1.10", "H2"))
    story.extend(bullets([
        "<b>Reconexión automática al volver al WT901:</b> al pasar de los sensores del teléfono al "
        "sensor BLE, la app intenta reconectar con el último sensor hasta dos veces; se puede cancelar "
        "durante el proceso y, si no responde, avisa y deja disponible «Conectar sensor».",
        "<b>Estado del sensor en Configuración:</b> la tarjeta SENSOR muestra la conexión real aunque la "
        "pantalla se abra después de conectar el WT901.",
        "<b>Grabación</b>: las muestras IMU se formatean y escriben en un hilo dedicado, sin Broadcast de "
        "alta frecuencia (menos consumo y más fluidez).",
        "<b>Importar ruta</b>: pide confirmación, valida que el CSV sea de RiderSense y limita el tamaño a "
        "50 MB y el número de rutas a 300.",
        "<b>Rendimiento</b>: análisis con arrays primitivos, vibración y curvas más rápidos, pantallas "
        "construidas al mostrarse y parser BLE más ligero.",
        "<b>Seguridad</b>: enlaces externos solo HTTPS de GitHub, credenciales de firma fuera del repositorio "
        "y R8 activado en las versiones de publicación.",
        "<b>PITCH y roll del teléfono</b> calculados con la gravedad (sensor de gravedad del sistema o "
        "acelerómetro, filtrada) y los ejes remapeados según la postura: se eliminan el sesgo de ~10° y las "
        "oscilaciones de los vectores de rotación de algunos móviles; el rumbo sigue usando el vector de "
        "rotación completo.",
        "<b>Barra de PITCH más fluida:</b> el marcador se anima entre lecturas, la pantalla de Inicio se "
        "refresca a ~15 Hz y, con la fuente Teléfono, los sensores se leen a 50 Hz.",
        "<b>PITCH con los sensores del teléfono:</b> se invierte el signo para que la columna suba "
        "cuando el móvil se inclina hacia arriba (+ arriba / − abajo). Con el WT901 no cambia.",
        "<b>Brújula con los sensores del teléfono:</b> con el móvil plano y la pantalla hacia arriba, "
        "al girar a la derecha los grados aumentan y al girar a la izquierda disminuyen, en el mismo "
        "sentido que la aguja.",
        "<b>Brújula:</b> la aguja roja apunta al rumbo magnético y gira en el mismo sentido que la moto; "
        "al girar a la derecha la aguja gira a la derecha y los grados aumentan (N=0°, E=90°, S=180°, O=270°).",
        "<b>Gráficas en vivo a 20 Hz</b>: Inclinación (Roll y Pitch, ±90° con las líneas de la inclinación "
        "máxima del rider), Velocidad GPS, Aceleración lateral, Vibración, Acelerómetro y Giroscopio. "
        "Selector de gráficas visibles, pausa, arrastre y zoom sobre 125 s de historial, doble toque para "
        "volver al directo y eje de tiempo relativo.",
        "<b>Valores actuales con color</b> por serie y avisos si no hay sensor o señal GPS.",
        "<b>Grabación</b> detenida también al salir con Atrás o retirar la tarea, con aviso si falla la "
        "escritura del CSV.",
        "<b>GPS filtrado</b> por precisión (hasta 30 m) y frescura (5 s): la velocidad vuelve a «—» sin fix "
        "fiable y el rumbo solo usa fixes válidos.",
        "<b>Comparativa de rutas</b> independiente desde Rutas y gráficas de rutas largas sin huecos.",
        "Una fila IMU por muestra, dt ampliado a 1 s, vibración como evento propio y correcciones de permisos.",
        "<b>Sensores del teléfono:</b> postura de montaje seleccionable (plano, paisaje o vertical) con "
        "pitch y roll remapeados a los ejes de la moto y nivelación guardada por fuente.",
        "Manual de uso en PDF disponible en la carpeta APKs y en las releases de GitHub.",
    ]))

    # ------------------------------------------------------------------ 2. Instalaci\u00f3n
    story.append(P("2. Instalaci\u00f3n", "H1"))
    story.append(P("2.1 Requisitos", "H2"))
    story.append(make_table(
        ["Elemento", "Requisito"],
        [
            ["Sistema", "Android 11 (API 30) o superior."],
            ["GPS", "Ubicaci\u00f3n activada. Se recomienda cielo abierto para una buena precisi\u00f3n."],
            ["Sensor WT901 (opcional)", "WT9011DCL-BT50 (WitMotion) o compatible con el perfil BLE "
                                        "FFE5/FFE4/FFE9, encendido y con bater\u00eda."],
            ["Tel\u00e9fono como sensor", "Aceler\u00f3metro, giroscopio y vector de rotaci\u00f3n; se usa "
                                          "cuando no hay WT901 conectado y as\u00ed lo eliges."],
            ["Permisos", "Ubicaci\u00f3n, Bluetooth (cerca) y notificaciones."],
        ],
        [4.4 * cm, 12.8 * cm],
    ))
    story.append(Spacer(1, 0.25 * cm))
    story.append(P("2.2 Descargar la aplicaci\u00f3n", "H2"))
    story.append(P(
        "El APK oficial se publica en GitHub: <b>github.com/LCJ355/RiderSense-Luky/releases</b>. "
        "Descarga el archivo <b>RiderSense-Luky-V-1.10.apk</b> de la \u00faltima release. "
        "Tambi\u00e9n puedes actualizar desde la propia app en <b>INFORMACI\u00d3N > Buscar actualizaci\u00f3n</b>, "
        "que compara la versi\u00f3n instalada con la publicada y ofrece el enlace de descarga del APK.",
    ))
    story.append(P("2.3 Instalar el APK", "H2"))
    story.extend(bullets([
        "Abre el archivo APK descargado en el m\u00f3vil.",
        "Si Android lo pide, activa <b>Instalar apps desconocidas</b> para el navegador o el gestor de "
        "archivos desde el que lo abres y vuelve a intentarlo.",
        "Pulsa <b>Instalar</b>. RiderSense-Luky no se distribuye por Play Store, as\u00ed que es normal que "
        "Android o Play Protect muestren un aviso al instalar un APK firmado manualmente.",
        "Para actualizar una versi\u00f3n anterior, instala el nuevo APK encima: se conservan las rutas y la "
        "configuraci\u00f3n. La firma debe coincidir; puedes comprobar la huella en "
        "<b>INFORMACI\u00d3N > Firma del APK</b>.",
    ]))
    story.append(P("2.4 Permisos", "H2"))
    story.append(make_table(
        ["Permiso", "Para qu\u00e9 se usa"],
        [
            ["Ubicaci\u00f3n", "Velocidad, posici\u00f3n, distancia y grabaci\u00f3n GPS de la ruta, tambi\u00e9n en "
                               "segundo plano mientras grabas."],
            ["Bluetooth", "Buscar y conectar el sensor WT901. Solo es necesario si usas el sensor externo."],
            ["Notificaciones", "Mostrar la notificaci\u00f3n de grabaci\u00f3n en curso con la acci\u00f3n Detener."],
        ],
        [4.0 * cm, 13.2 * cm],
    ))
    story.append(Spacer(1, 0.25 * cm))
    story.append(P("2.5 Primer arranque", "H2"))
    story.append(P(
        "Al abrir la app por primera vez ver\u00e1s la pantalla principal con el medidor de inclinaci\u00f3n, "
        "la br\u00fajula y la velocidad GPS. Sin sensor conectado y sin GPS, los valores aparecen vac\u00edos. "
        "Elige la fuente de sensor en <b>Configuraci\u00f3n > SENSOR</b> o tocando los iconos de Bluetooth "
        "y tel\u00e9fono situados arriba a la derecha de la tarjeta del medidor.",
    ))

    # ------------------------------------------------------------------ 3. Pantalla principal
    story.append(P("3. Pantalla principal", "H1"))
    story.append(P(
        "La pantalla de inicio concentra la informaci\u00f3n en tiempo real y el control de la grabaci\u00f3n. "
        "Los datos se actualizan solo mientras esta pantalla est\u00e1 visible, para ahorrar bater\u00eda.",
    ))
    story.append(figure("home.png", 6.4, "Figura 1. Pantalla principal: medidor de inclinaci\u00f3n con pitch, "
                        "br\u00fajula, GPS, accesos a Rutas, Ver y Configuraci\u00f3n, y bot\u00f3n Guardar Ruta."))
    story.append(P("3.1 Medidor de inclinaci\u00f3n y pitch", "H2"))
    story.extend(bullets([
        "El arco central muestra la <b>inclinaci\u00f3n (roll)</b> de la moto con el valor en grados y las marcas "
        "rojas del \u00e1ngulo m\u00e1ximo configurado en RIDER.",
        "La <b>columna vertical de la izquierda (PITCH)</b> representa el cabeceo: valores positivos hacia "
        "arriba y negativos hacia abajo.",
        "Los <b>marcadores de m\u00e1ximos y m\u00ednimos</b> se\u00f1alan el pico m\u00e1ximo y m\u00ednimo alcanzados; "
        "se reinician al comenzar una grabaci\u00f3n, al desconectar el sensor y al usar el nivelador.",
        "El bot\u00f3n de <b>nivelado</b> de la tarjeta (icono de diana) aplica la postura actual como referencia "
        "de 0\u00b0 y reinicia las marcas de picos. La misma funci\u00f3n est\u00e1 en Configuraci\u00f3n > SENSOR.",
        "El marcador de <b>PITCH</b> se anima entre lecturas y la pantalla se refresca a ~15 Hz, de modo "
        "que la columna se mueve con suavidad; con la fuente Teléfono los sensores se leen a 50 Hz.",
    ]))
    story.append(P("3.2 Brújula", "H2"))
    story.append(P(
        "La brújula circular muestra el rumbo magnético en grados (000° a 359°) en el centro, con la rosa de "
        "los vientos fija (N arriba, E a la derecha, S abajo y O a la izquierda). La aguja roja apunta hacia "
        "el rumbo: al girar a la derecha la aguja gira a la derecha y los grados aumentan (N=0°, E=90°, "
        "S=180°, O=270°). El rumbo se calcula a partir del yaw del WT901 (invertido porque su yaw crece en "
        "sentido antihorario) o del azimut de los sensores del teléfono. Aleja el móvil o el sensor de masas "
        "metálicas y altavoces para evitar desviaciones.",
    ))
    story.append(P("3.3 Velocidad GPS", "H2"))
    story.append(P(
        "El bloque <b>GPS</b> muestra la velocidad en km/h cuando hay se\u00f1al v\u00e1lida. Si aparece una raya, "
        "a\u00fan no hay fix o faltan permisos de ubicaci\u00f3n.",
    ))
    story.append(P("3.4 Fuente de sensor (BLE o Tel\u00e9fono)", "H2"))
    story.append(P(
        "En la esquina superior derecha de la tarjeta del medidor hay dos iconos: <b>Bluetooth</b> (WT901) y "
        "<b>tel\u00e9fono</b>. Toca uno para cambiar de fuente directamente; el icono activo se muestra en verde. "
        "El cambio es siempre manual y no se permite mientras hay una grabaci\u00f3n en curso.",
    ))
    story.append(P("3.5 Grabaci\u00f3n", "H2"))
    story.append(P(
        "El bot\u00f3n inferior cambia entre <b>Guardar Ruta</b> y <b>Detener</b>. El anillo del cron\u00f3metro "
        "indica el estado: <b>verde</b> listo para grabar, <b>gris</b> no disponible (faltan permisos, GPS o "
        "sensor) y <b>rojo</b> grabando. Durante la grabaci\u00f3n la barra inferior permanece visible en todas "
        "las pantallas de la app.",
    ))
    story.append(P("3.6 Navegaci\u00f3n", "H2"))
    story.append(make_table(
        ["Acceso", "Funci\u00f3n"],
        [
            ["Configuraci\u00f3n (arriba izquierda)", "Ajustes de RIDER, SENSOR y EVALUACI\u00d3N."],
            ["Informaci\u00f3n (arriba derecha)", "Ayuda, actualizaciones, privacidad, firma del APK, historial, "
                                                 "sugerencias y compartir la app."],
            ["Rutas (izquierda de la br\u00fajula)", "Lista de rutas guardadas y acciones sobre ellas."],
            ["Ver (derecha de la br\u00fajula)", "Lecturas en vivo en modo Gr\u00e1ficas o Texto."],
        ],
        [5.2 * cm, 12.0 * cm],
    ))

    # ------------------------------------------------------------------ 4. Sensor
    story.append(P("4. Sensor y conexi\u00f3n", "H1"))
    story.append(P("4.1 Conectar el WT901 por Bluetooth LE", "H2"))
    story.extend(bullets([
        "Enciende el WT901 y col\u00f3calo sujeto a la moto en una posici\u00f3n firme.",
        "En la app abre <b>Configuraci\u00f3n > SENSOR</b> y pulsa <b>Conectar</b> (o Cambiar sensor).",
        "Selecciona tu WT901 en la lista de dispositivos cercanos. La app ordena por nombre WitMotion e "
        "intensidad de se\u00f1al y muestra el estado de la conexi\u00f3n.",
        "Cuando aparece <b>WT901 conectado</b>, los datos del sensor alimentan el medidor, la br\u00fajula y "
        "la grabaci\u00f3n. Puedes desconectarlo con el bot\u00f3n correspondiente.",
    ]))
    story.append(P(
        "La app recuerda el \u00faltimo sensor y puede reconectar al abrirla seg\u00fan los interruptores de "
        "reconexi\u00f3n y de filtro de sensores WitMotion disponibles en la secci\u00f3n SENSOR. Al cambiar "
        "de los sensores del tel\u00e9fono al WT901, reintenta autom\u00e1ticamente con el \u00faltimo sensor "
        "hasta dos veces (se puede cancelar); si no responde, avisa con un mensaje y deja el bot\u00f3n "
        "Conectar sensor disponible.",
    ))
    story.append(P("4.2 Usar los sensores del teléfono", "H2"))
    story.append(P(
        "Si eliges la fuente <b>Teléfono</b>, la app usa el vector de rotación junto con el acelerómetro "
        "y el giroscopio del móvil. Sujeta el móvil a la moto con una orientación fija y estable, indica "
        "cómo va montado en <b>Configuración > SENSOR > Postura del móvil</b> y, una vez colocado, aplica "
        "el nivelador a 0°.",
    ))
    story.extend(bullets([
        "<b>Plano · borde superior al frente:</b> móvil tumbado con la pantalla hacia arriba y el borde "
        "superior mirando al frente de la moto; es la postura equivalente al WT901.",
        "<b>Plano · borde superior hacia ti:</b> igual pero con el borde superior mirando al rider.",
        "<b>Paisaje:</b> móvil tumbado en horizontal, con el borde superior hacia la izquierda o la derecha "
        "de la moto según el soporte.",
        "<b>Vertical:</b> móvil de pie en un soporte, con la pantalla mirando al rider (lo habitual en el "
        "manillar) o hacia delante.",
        "La app remapea los ejes del móvil a los de la moto, de modo que el <b>PITCH</b> es siempre el "
        "cabeceo, el <b>roll</b> la inclinación lateral y la brújula el rumbo del avance, aunque el móvil "
        "vaya de pie o en paisaje.",
        "Con el teléfono, el <b>PITCH</b> se invierte para que la columna suba cuando el móvil se "
        "inclina hacia arriba (convención + arriba / − abajo); con el WT901 se mantiene su convención.",
        "<b>Actitud por gravedad:</b> el PITCH y el roll se calculan con la gravedad del móvil (sensor de "
        "gravedad del sistema o acelerómetro) y se filtran; el rumbo de la brújula se toma del vector de "
        "rotación completo. Así la inclinación no arrastra el sesgo de los vectores de rotación de algunos "
        "móviles.",
    ]))
    story.append(P("4.3 Nivelador «Poner a 0»", "H2"))
    story.append(P(
        "Sirve para compensar el montaje del sensor o del móvil. Con la moto recta y en una superficie "
        "plana, pulsa el botón de nivelado (icono de diana en la tarjeta del medidor) o "
        "<b>Configuración > SENSOR > Poner a 0</b>. La app guarda los desplazamientos de roll y pitch y los "
        "resta de las lecturas; también reinicia los picos máximo y mínimo. La referencia del WT901 y la "
        "del teléfono se guardan por separado, así que nivelar una fuente no desplaza la otra.",
    ))
    story.append(P("4.4 Par\u00e1metros del WT901", "H2"))
    story.append(P(
        "En <b>Configuraci\u00f3n > SENSOR > PAR\u00c1METROS DEL WT901</b> puedes consultar y cambiar la "
        "configuraci\u00f3n del sensor:",
    ))
    story.append(make_table(
        ["Par\u00e1metro", "Opciones", "Observaciones"],
        [
            ["Frecuencia de salida", "10 Hz, 20 Hz o 50 Hz",
             "A mayor frecuencia, m\u00e1s resoluci\u00f3n y mayor consumo de bater\u00eda y caudal BLE."],
            ["Modo de ejes", "9 ejes \u00b7 br\u00fajula / 6 ejes",
             "El modo de 9 ejes usa el magnet\u00f3metro y es recomendable para la br\u00fajula; 6 ejes no lo usa."],
            ["Datos que emite", "Aceleraci\u00f3n, Giroscopio, \u00c1ngulos, Magnet\u00f3metro",
             "Casillas de contenido; por defecto aceleraci\u00f3n, giroscopio y \u00e1ngulos."],
            ["Aplicar al WT901", "Bot\u00f3n de env\u00edo",
             "Env\u00eda desbloqueo, modo de ejes, frecuencia, contenido y guardado, con pausas de 140 ms entre "
             "comandos. Los cambios quedan guardados en la memoria del sensor."],
        ],
        [3.5 * cm, 4.6 * cm, 9.1 * cm],
    ))
    story.append(Spacer(1, 0.2 * cm))
    story.append(P(
        "<b>Condiciones:</b> solo se puede aplicar con el WT901 conectado y nunca durante una grabaci\u00f3n. "
        "La app guarda tu selecci\u00f3n en sus preferencias para futuras conexiones.",
        "Note",
    ))

    # ------------------------------------------------------------------ 5. Configuraci\u00f3n
    story.append(P("5. Configuraci\u00f3n", "H1"))
    story.append(P(
        "Configuraci\u00f3n se organiza en tres pesta\u00f1as: <b>RIDER</b>, <b>SENSOR</b> y <b>EVALUACI\u00d3N</b>. "
        "Los valores se guardan en el dispositivo.",
    ))
    story.append(P("5.1 RIDER", "H2"))
    story.extend(bullets([
        "<b>Nombre y moto:</b> se usan para nombrar las rutas nuevas y personalizar la app.",
        "<b>\u00c1ngulo m\u00e1ximo de inclinaci\u00f3n:</b> define las marcas rojas del medidor y el l\u00edmite "
        "visual de referencia.",
    ]))
    story.append(P("5.2 SENSOR", "H2"))
    story.append(P(
        "Incluye la fuente activa (WT901 BLE o Tel\u00e9fono), el estado y la conexión Bluetooth, la reconexi\u00f3n "
        "autom\u00e1tica, el filtro de sensores WitMotion, la secci\u00f3n de GPS del tel\u00e9fono con el estado del "
        "permiso y del \u00faltimo fix, el nivelador a 0\u00b0 y los par\u00e1metros del WT901 descritos en el "
        "apartado 4.",
    ))
    story.append(P("5.3 EVALUACI\u00d3N", "H2"))
    story.append(P(
        "Los umbrales de evaluaci\u00f3n se ajustan con deslizadores y afectan tanto al an\u00e1lisis de rutas como "
        "a la detecci\u00f3n de eventos en vivo. El bot\u00f3n <b>Restablecer valores</b> recupera los valores por "
        "defecto.",
    ))
    story.append(make_table(
        ["Par\u00e1metro", "Rango", "Por defecto", "Qu\u00e9 controla"],
        [
            ["Acelerada brusca", "1 \u2013 5 m/s\u00b2", "2,5 m/s\u00b2", "Aceleraciones sostenidas que restan nota."],
            ["Frenada brusca", "1,5 \u2013 6 m/s\u00b2", "3,0 m/s\u00b2", "Frenadas sostenidas que restan nota."],
            ["Inclinaci\u00f3n alta", "15 \u2013 50\u00b0", "30\u00b0", "Inclinaci\u00f3n m\u00ednima para marcar exceso."],
            ["Velocidad m\u00ednima para inclinaci\u00f3n", "5 \u2013 40 km/h", "15 km/h",
             "Solo se eval\u00faa la inclinaci\u00f3n por encima de esta velocidad."],
            ["Cambio brusco de inclinaci\u00f3n", "20 \u2013 100 \u00b0/s", "45 \u00b0/s",
             "Velocidad de giro/balanceo considerada brusca."],
            ["L\u00edmite de velocidad", "60 \u2013 200 km/h", "120 km/h",
             "L\u00edmite para excesos y l\u00ednea de referencia en la gr\u00e1fica de velocidad. 200 km/h = sin l\u00edmite."],
            ["Vibraci\u00f3n alta", "0,05 \u2013 0,40 g", "0,15 g", "Umbral de vibraci\u00f3n RMS."],
        ],
        [4.4 * cm, 2.5 * cm, 2.2 * cm, 8.1 * cm],
    ))

    # ------------------------------------------------------------------ 6. Grabaci\u00f3n
    story.append(P("6. Grabaci\u00f3n de rutas", "H1"))
    story.extend(bullets([
        "Comprueba que hay GPS y la fuente de sensor deseada; el anillo del cron\u00f3metro debe estar verde.",
        "Pulsa <b>Guardar Ruta</b>. El anillo pasa a rojo, comienza el cron\u00f3metro y aparece una notificaci\u00f3n "
        "con la acci\u00f3n <b>Detener</b>.",
        "La grabaci\u00f3n sigue activa en segundo plano aunque cambies de pantalla o apagues la pantalla. "
        "Los datos se escriben en un CSV con b\u00fafer y se vuelcan cada segundo.",
        "Pulsa <b>Detener</b> (en la barra inferior o en la notificaci\u00f3n) para guardar la ruta en la "
        "pantalla Rutas.",
    ]))
    story.append(P(
        "Cada ruta se guarda con un nombre como <b>Rider_&lt;nombre&gt;_AAAAMMDD_HHMMSS.csv</b>. El archivo "
        "incluye filas GPS (posici\u00f3n, precisi\u00f3n, velocidad, altitud) y filas IMU (aceleraciones, "
        "velocidades angulares, roll, pitch, yaw, magnet\u00f3metro y datos de curva), con marcas de tiempo "
        "absoluta y monot\u00f3nica para que un cambio de hora no desordene las series.",
    ))
    story.append(P(
        "Si la app se cierra inesperadamente durante una grabaci\u00f3n, al volver a abrir se limpia la marca "
        "de grabaci\u00f3n hu\u00e9rfana para no dejar la interfaz bloqueada.",
    ))

    # ------------------------------------------------------------------ 7. Rutas
    story.append(P("7. Rutas", "H1"))
    story.append(P(
        "La pantalla Rutas lista las grabaciones guardadas. Marca las casillas de las rutas que quieras y usa "
        "las acciones comunes:",
    ))
    story.append(make_table(
        ["Acci\u00f3n", "Qu\u00e9 hace"],
        [
            ["Analizar", "Abre la ficha de an\u00e1lisis de la ruta seleccionada (una sola)."],
            ["Borrar", "Elimina las rutas seleccionadas, con confirmaci\u00f3n."],
            ["Compartir", "Env\u00eda los CSV seleccionados a otras apps."],
            ["Exportar", "Genera un ZIP con los CSV seleccionados y lo comparte."],
            ["Importar ruta (CSV)", "Importa rutas desde un CSV de RiderSense. Pide confirmación, valida el "
                                   "formato y limita el tamaño (50 MB) y el número de rutas (300)."],
            ["Comparar rutas", "Abre la comparativa de notas de dos o m\u00e1s rutas."],
            ["Borrar todas las rutas", "Elimina todas las rutas guardadas, con confirmaci\u00f3n."],
        ],
        [4.6 * cm, 12.6 * cm],
    ))

    # ------------------------------------------------------------------ 8. Ver
    story.append(P("8. Pantalla Ver (en vivo)", "H1"))
    story.append(P(
        "El acceso <b>Ver</b>, a la derecha de la brújula, permite alternar entre <b>Gráficas</b> y "
        "<b>Texto</b>. En modo Gráficas se muestrean las series a 20 Hz y se dibujan en ventanas de 15, 30 "
        "o 60 segundos con el eje de tiempo relativo al instante actual. Por defecto se muestran Inclinación, "
        "Velocidad GPS, Aceleración lateral y Vibración; el botón <b>Elegir gráficas</b> permite activar "
        "también Acelerómetro y Giroscopio y recuerda la selección.",
    ))
    story.extend(bullets([
        "<b>Inclinación:</b> Roll y Pitch en una escala fija de ±90°, con líneas de referencia en la "
        "inclinación máxima configurada para el rider.",
        "<b>Velocidad GPS:</b> velocidad actual y máximo de la ventana visible; sin fix fresco se muestra "
        "«—» y la gráfica queda en hueco.",
        "<b>A. lateral:</b> estimación tan(roll) en g, con signo, siempre que el sensor dé inclinación.",
        "<b>Vibración:</b> RMS de alta frecuencia de los últimos 500 ms con la línea del umbral de "
        "evaluación. <b>Acelerómetro:</b> módulo de la aceleración. <b>Giroscopio:</b> eje Z (guiñada).",
        "<b>Pausar / Reanudar</b> congela todas las gráficas en el mismo instante. Arrastrando en horizontal "
        "se revisa hasta 125 s de historial; con dos dedos se hace zoom (2 a 125 s) y con doble toque se "
        "vuelve al directo.",
        "Cada tarjeta muestra el valor actual de sus series con su color y un aviso si no hay sensor o señal "
        "GPS. El muestreo solo corre mientras esta pantalla está visible y sin pausa.",
    ]))

    # ------------------------------------------------------------------ 9. An\u00e1lisis
    story.append(P("9. An\u00e1lisis de la ruta", "H1"))
    story.append(P(
        "Al analizar una ruta, la app procesa el CSV en segundo plano y muestra la evaluaci\u00f3n del piloto, "
        "el resumen, los eventos detectados, las gr\u00e1ficas de la ruta, la comparativa y las notas de "
        "fiabilidad.",
    ))
    story.append(P("9.1 Evaluaci\u00f3n del piloto", "H2"))
    story.append(P(
        "La nota global va de 0 a 100 y se acompa\u00f1a de un perfil: <b>Muy suave</b> (85 o m\u00e1s), "
        "<b>Equilibrado</b> (70 o m\u00e1s), <b>Deportivo</b> (50 o m\u00e1s) o <b>Agresivo</b> (menos de 50). "
        "Los bloques sin datos suficientes se excluyen y su peso se reparte entre los disponibles; se necesita "
        "al menos la mitad del peso total para calcular la nota global.",
    ))
    story.append(make_table(
        ["Bloque", "Peso", "Qu\u00e9 valora"],
        [
            ["Suavidad", "30 %", "Aceleradas y frenadas bruscas detectadas con el GPS."],
            ["Curvas e inclinaci\u00f3n", "30 %", "Inclinaci\u00f3n m\u00e1xima y porcentaje de tiempo sobre el umbral; "
                                               "incluye curvas informativas."],
            ["Velocidad y ritmo", "20 %", "Excesos sobre el l\u00edmite y cambios fuertes de ritmo."],
            ["Vibraci\u00f3n y estabilidad", "20 %", "Vibraci\u00f3n RMS medida por el sensor."],
        ],
        [4.3 * cm, 1.6 * cm, 11.3 * cm],
    ))
    story.append(Spacer(1, 0.2 * cm))
    story.append(P("9.2 Resumen y eventos", "H2"))
    story.append(P(
        "El resumen muestra duraci\u00f3n, distancia, velocidad media y m\u00e1xima, inclinaci\u00f3n m\u00e1xima y p90, "
        "n\u00famero de curvas y vibraci\u00f3n media. La lista de eventos est\u00e1 ordenada por hora e indica si "
        "restan puntos o son informativos (por ejemplo, las curvas detectadas). Al tocar un evento se resalta "
        "su marca en la gr\u00e1fica y se coloca el cursor en ese instante.",
    ))
    story.append(P("9.3 Gr\u00e1ficas de la ruta", "H2"))
    story.append(P(
        "La tarjeta <b>GR\u00c1FICAS DE LA RUTA</b> permite cambiar de serie con las pesta\u00f1as superiores "
        "(desl\u00edzalas en horizontal para ver todas):",
    ))
    story.append(make_table(
        ["Pesta\u00f1a", "Contenido"],
        [
            ["Inclinaci\u00f3n", "Roll (lima) y Pitch (cian) en grados; sombreado de curvas detectadas "
                                 "(verde a la derecha, rojo a la izquierda)."],
            ["Velocidad", "Velocidad GPS con l\u00ednea discontinua roja del l\u00edmite configurado y tri\u00e1ngulos "
                           "de acelerada (hacia arriba) y frenada (hacia abajo) en la base."],
            ["A. lateral", "Aceleraci\u00f3n lateral estimada a partir de la inclinaci\u00f3n y la velocidad, en g."],
            ["Vibraci\u00f3n", "Vibraci\u00f3n RMS en g."],
            ["Incl. vs Vel.", "Vista combinada con doble eje: Roll en grados (eje izquierdo, lima) y Velocidad "
                              "en km/h (eje derecho, cian), tambi\u00e9n con sombreado de curvas."],
        ],
        [2.8 * cm, 14.4 * cm],
    ))
    story.append(Spacer(1, 0.25 * cm))
    story.append(figure("grafica_inclinacion.png", 6.5, "Figura 2. Gr\u00e1fica de Inclinaci\u00f3n: Roll y Pitch, "
                        "sombreado de curvas, marcadores agrupados, mini-mapa, leyenda y estad\u00edsticas."))
    story.append(figure("grafica_combinada.png", 6.5, "Figura 3. Vista Incl. vs Vel. con doble eje y "
                        "estad\u00edsticas de la serie principal (Roll)."))
    story.append(P("Controles de las gr\u00e1ficas", "H2"))
    story.append(make_table(
        ["Acci\u00f3n", "Efecto"],
        [
            ["Tocar la gr\u00e1fica", "Coloca el cursor de lectura: muestra hora, valores y evento cercano."],
            ["Arrastrar el cursor", "Mueve el cursor por la traza."],
            ["Arrastrar fuera del cursor", "Desplaza la ventana visible."],
            ["Pinza o botones \u2212 / + ", "Acerca o aleja el zoom."],
            ["100%", "Vuelve a mostrar la ruta completa."],
            ["Doble toque", "Restablece el zoom y muestra toda la ruta."],
            ["Mini-mapa inferior", "Toca o arrastra el recuadro para saltar a otro tramo."],
            ["Presets 30 s / 1 min / 5 min / Todo", "Fija la ventana visible; el preset activo se resalta."],
            ["\u2039 / \u203a", "Salta al evento anterior o siguiente y centra la vista si hace falta."],
            ["Eventos", "Muestra u oculta marcas, bandas y banderines de eventos."],
            ["COMPARTIR PNG", "Exporta la gr\u00e1fica actual como imagen PNG y la comparte."],
            ["AMPLIAR", "Abre la gr\u00e1fica en un di\u00e1logo grande con su propio zoom, cursor y mini-mapa."],
        ],
        [5.3 * cm, 11.9 * cm],
    ))
    story.append(Spacer(1, 0.2 * cm))
    story.append(P(
        "Bajo la gr\u00e1fica, la <b>tabla de estad\u00edsticas</b> compara la ventana visible con la ruta completa "
        "(m\u00ednimo, media y m\u00e1ximo de la serie principal). Los marcadores de eventos muy pr\u00f3ximos se "
        "agrupan en una insignia con su recuento; al hacer zoom se separan. El evento seleccionado se dibuja "
        "en blanco y con una banda de \u00b11,5 s.",
    ))
    story.append(P("9.4 Vista ampliada y sincronizaci\u00f3n", "H2"))
    story.append(P(
        "Al pulsar <b>AMPLIAR</b> se abre la gr\u00e1fica activa en un di\u00e1logo grande. Dentro puedes usar los "
        "presets, el cursor, el zoom, el mini-mapa y <b>COMPARTIR PNG</b>. Al cerrar con <b>CERRAR</b>, la "
        "tarjeta adopta la misma ventana y posici\u00f3n del cursor.",
    ))
    story.append(P("9.5 Compartir la gr\u00e1fica como PNG", "H2"))
    story.append(P(
        "El bot\u00f3n <b>COMPARTIR PNG</b> genera una imagen de 1080 p\u00edxeles de ancho con la cabecera "
        "(RiderSense-Luky, ruta y serie), la gr\u00e1fica tal como se ve (zoom, cursor, curvas y marcas) y un "
        "pie con las estad\u00edsticas de la ventana y de la ruta completa. Se abre el selector de Android para "
        "guardarla o enviarla. El archivo se crea como <b>grafica_&lt;ruta&gt;.png</b>.",
    ))
    story.append(figure("export_png.png", 9.5, "Figura 4. Ejemplo de gr\u00e1fica exportada como PNG."))
    story.append(P("9.6 Comparativa de rutas", "H2"))
    story.append(P(
        "En la secci\u00f3n <b>COMPARATIVA</b>, el bot\u00f3n <b>Comparar con otras rutas</b> permite elegir hasta "
        "tres rutas guardadas. El an\u00e1lisis se ejecuta en segundo plano y muestra una tabla con nota, perfil, "
        "bloques, duraci\u00f3n, distancia, velocidades, inclinaci\u00f3n, curvas y eventos. Solo las notas se "
        "marcan en verde (mejor) o rojo (peor) respecto a la ruta actual.",
    ))
    story.append(P(
        "Desde esa tabla, <b>Ver gr\u00e1ficas superpuestas</b> abre una comparativa gr\u00e1fica con la ruta actual "
        "y las comparadas. Elige la m\u00e9trica (Inclinaci\u00f3n, Velocidad, A. lateral o Vibraci\u00f3n) y la "
        "alineaci\u00f3n:",
    ))
    story.append(make_table(
        ["Alineaci\u00f3n", "C\u00f3mo compara"],
        [
            ["Tiempo", "Superpone las rutas desde el inicio (tiempo transcurrido)."],
            ["Distancia", "Alinea por distancia GPS acumulada."],
            ["Lugar (GPS)", "Solo dibuja la otra ruta en los puntos a menos de 45 m de la ruta actual. "
                            "A\u00f1ade el porcentaje de coincidencia GPS y una nota explicativa. Es la opci\u00f3n "
                            "m\u00e1s \u00fatil para comparar la misma carretera aunque las rutas empiecen en sitios "
                            "distintos."],
        ],
        [3.0 * cm, 14.2 * cm],
    ))
    story.append(Spacer(1, 0.2 * cm))
    story.append(P(
        "El di\u00e1logo incluye tambi\u00e9n un <b>trazado GPS</b> de las rutas (norte arriba) con los colores de "
        "cada serie, una tabla con la media y el m\u00e1ximo de cada ruta y, en modo Lugar, la fila "
        "<b>Coincide GPS</b>. El cursor de la gr\u00e1fica muestra la hora (o distancia) y el valor de cada ruta. "
        "El contenido del di\u00e1logo se puede desplazar verticalmente.",
    ))
    story.append(figure("comparativa_gps.png", 6.5, "Figura 5. Comparativa superpuesta en modo Lugar (GPS), con "
                        "trazado de la ruta, estad\u00edsticas y porcentaje de coincidencia."))
    story.append(P("9.7 Fiabilidad y limitaciones", "H2"))
    story.extend(bullets([
        "La inclinaci\u00f3n depende del montaje y de la calibraci\u00f3n del sensor o del m\u00f3vil; usa el "
        "nivelador con la moto recta.",
        "El GPS a 1 Hz solo detecta aceleradas y frenadas sostenidas de al menos 1 segundo.",
        "La vibraci\u00f3n y la inclinaci\u00f3n conviene ajustarlas con rutas reales en Configuraci\u00f3n > "
        "EVALUACI\u00d3N.",
        "La nota y el perfil son orientativos: no son un peritaje ni un consejo de seguridad. No aumentes la "
        "inclinaci\u00f3n para mejorar la nota.",
    ]))

    # ------------------------------------------------------------------ 10. Informaci\u00f3n
    story.append(P("10. Informaci\u00f3n, ayuda y actualizaciones", "H1"))
    story.append(P(
        "El bot\u00f3n <b>INFORMACI\u00d3N</b> de la parte superior abre un men\u00f1 con p\u00e1ginas de ayuda: "
        "b\u00fasqueda de actualizaciones, instrucciones, rutas, privacidad, firma del APK, historial de versiones, "
        "sugerencias, compartir la app y cr\u00e9ditos.",
    ))
    story.append(P("<b>Buscar actualizaci\u00f3n</b>", "H2"))
    story.extend(bullets([
        "Consulta las releases y etiquetas publicadas en <b>LCJ355/RiderSense-Luky</b> y compara la versi\u00f3n "
        "m\u00e1s alta con la instalada.",
        "Si est\u00e1s al d\u00eda, lo indica. Si hay una versi\u00f3n nueva, muestra <b>ABRIR DESCARGA</b> con el "
        "enlace al APK adjunto de la release.",
        "Si no hay releases o falla la conexi\u00f3n, ofrece <b>ABRIR GITHUB</b> o <b>COMPROBAR OTRA VEZ</b>.",
        "La app necesita el permiso de Internet solo para esta comprobaci\u00f3n y para abrir enlaces.",
    ]))

    # ------------------------------------------------------------------ 11. Privacidad
    story.append(P("11. Privacidad y datos", "H1"))
    story.extend(bullets([
        "RiderSense-Luky no tiene cuentas, publicidad ni servidores propios.",
        "Las rutas, ajustes y preferencias se guardan \u00fanicamente en tu m\u00f3vil.",
        "Las rutas solo salen del dispositivo cuando t\u00fa las compartes o exportas.",
        "Al compartir una ruta se adjunta el CSV; al compartir una gr\u00e1fica se adjunta un PNG.",
        "La app no vende ni comparte datos con terceros.",
    ]))

    # ------------------------------------------------------------------ 12. FAQ
    story.append(P("12. Preguntas frecuentes y soluci\u00f3n de problemas", "H1"))
    story.append(make_table(
        ["Situaci\u00f3n", "Comprobaciones"],
        [
            ["No aparece el WT901", "Pulsa Conectar; acerca el sensor; comprueba que est\u00e1 encendido y con "
                                    "bater\u00eda; revisa los permisos de Bluetooth; desactiva y vuelve a activar el "
                                    "filtro de sensores WitMotion si no lo encuentras."],
            ["No puedo aplicar los par\u00e1metros del WT901", "Debe estar conectado y no puede haber una "
                                                             "grabaci\u00f3n en curso."],
            ["La br\u00fajula no coincide", "Al\u00e9jate de metales y altavoces; usa el modo de 9 ejes; evita "
                                          "calibrar cerca de masas met\u00e1licas. En modo tel\u00e9fono puede haber "
                                          "m\u00e1s desviaci\u00f3n."],
            ["La inclinaci\u00f3n no es cero con la moto recta", "Usa el nivelador a 0\u00b0 sobre superficie plana "
                                                             "y con la moto derecha; revisa que el sensor no se "
                                                             "haya movido."],
            ["Sin velocidad GPS", "Activa Ubicaci\u00f3n y permisos de ubicaci\u00f3n; sal a cielo abierto; espera "
                                  "al primer fix."],
            ["No se detectan curvas o eventos", "Revisa los umbrales de EVALUACI\u00d3N; la inclinaci\u00f3n solo se "
                                                "eval\u00faa por encima de la velocidad m\u00ednima; el GPS a 1 Hz "
                                                "limita aceleradas y frenadas."],
            ["La grabaci\u00f3n se corta con la pantalla apagada", "Desactiva la optimizaci\u00f3n de bater\u00eda o "
                                                                 "la restricci\u00f3n de segundo plano para RiderSense-Luky "
                                                                 "en los ajustes del sistema y permite las notificaciones."],
            ["No aparece una actualizaci\u00f3n", "Comprueba la conexi\u00f3n y que la release est\u00e9 publicada en "
                                                "GitHub; pulsa COMPROBAR OTRA VEZ."],
            ["Aviso al instalar el APK", "Es normal fuera de Play Store. Verifica la huella de firma en "
                                         "INFORMACI\u00d3N > Firma del APK."],
        ],
        [4.6 * cm, 12.6 * cm],
    ))

    # ------------------------------------------------------------------ 13. Ap\u00e9ndice
    story.append(P("13. Ap\u00e9ndice", "H1"))
    story.append(P("13.1 Recomendaciones de configuraci\u00f3n", "H2"))
    story.extend(bullets([
        "<b>WT901:</b> 10 Hz es una tasa inicial equilibrada; sube a 20 o 50 Hz solo si necesitas m\u00e1s "
        "resoluci\u00f3n y aceptas mayor consumo. Usa 9 ejes para la br\u00fajula.",
        "<b>Contenido:</b> activa al menos aceleraci\u00f3n, giroscopio y \u00e1ngulos; el magnet\u00f3metro es "
        "necesario para el rumbo magn\u00e9tico en modo 9 ejes.",
        "<b>Montaje:</b> sujeta el sensor o el m\u00f3vil con rigidez; cualquier vibraci\u00f3n a\u00f1adida altera "
        "la medici\u00f3n.",
        "<b>Umbrales:</b> aj\u00fastalos a tu moto, neum\u00e1ticos y estilo de conducci\u00f3n despu\u00e9s de "
        "revisar varias rutas reales.",
    ]))
    story.append(P("13.2 Enlaces \u00fatiles", "H2"))
    story.append(make_table(
        ["Recurso", "Direcci\u00f3n"],
        [
            ["Repositorio", "https://github.com/LCJ355/RiderSense-Luky"],
            ["Releases y APK", "https://github.com/LCJ355/RiderSense-Luky/releases"],
            ["Carpeta APKs", "https://github.com/LCJ355/RiderSense-Luky/tree/main/APKs"],
            ["Manual en PDF", "APKs/Manual-RiderSense-Luky.pdf"],
            ["Sugerencias y fallos", "https://github.com/LCJ355/RiderSense-Luky/issues/new"],
        ],
        [3.8 * cm, 13.4 * cm],
    ))
    story.append(Spacer(1, 0.4 * cm))
    story.append(P(
        "RiderSense-Luky V-1.10 · Manual generado para acompañar a la release V-1.10. "
        "Conduce con precauci\u00f3n y no manipules el m\u00f3vil mientras est\u00e1s en marcha.",
        "Caption",
    ))

    return story


def main():
    os.makedirs(os.path.dirname(OUTPUT), exist_ok=True)
    doc = ManualDoc(OUTPUT)
    doc.multiBuild(build_story())
    print("PDF generado:", OUTPUT)


if __name__ == "__main__":
    main()
