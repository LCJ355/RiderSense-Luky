package com.ridersense.luky

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ShareRouteActivity : Activity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)

        val uri = when (intent?.action) {
            Intent.ACTION_SEND -> if (android.os.Build.VERSION.SDK_INT >= 33)
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
            Intent.ACTION_VIEW -> intent.data
            else -> null
        }

        if (uri == null) {
            finish()
            return
        }

        try {
            val directory = File(filesDir, "rides").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val destination = uniqueFile(directory, "Ruta_recibida_$stamp.csv")
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destination).use { output -> input.copyTo(output) }
            } ?: throw IllegalArgumentException("No se pudo leer el archivo recibido")

            Toast.makeText(this, "Ruta recibida e importada", Toast.LENGTH_LONG).show()
            val main = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra("imported_route", destination.absolutePath)
            }
            startActivity(main)
        } catch (error: Exception) {
            Toast.makeText(this, "No se pudo importar la ruta: ${error.localizedMessage ?: "archivo no v?lido"}", Toast.LENGTH_LONG).show()
        } finally {
            finish()
        }
    }

    private fun uniqueFile(directory: File, name: String): File {
        var file = File(directory, name)
        var index = 2
        while (file.exists()) {
            val base = name.removeSuffix(".csv")
            file = File(directory, "${base}_$index.csv")
            index++
        }
        return file
    }
}
