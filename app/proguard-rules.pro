# Reglas de R8/ProGuard para RiderSense-Luky.
# Las actividades, el servicio y el FileProvider se declaran en AndroidManifest.xml, por lo que R8
# conserva sus clases y constructores. AndroidX Core incluye sus propias reglas para FileProvider.
# No se usa reflexión ni serialización por nombre en el código de la app.
-keepattributes SourceFile,LineNumberTable
