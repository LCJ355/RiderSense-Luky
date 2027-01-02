package com.ridersense.luky

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Recibe una ruta CSV compartida o abierta desde otra app. Pide confirmación antes de importarla y
 * aplica los límites de tamaño, formato y número de rutas de [RouteImport].
 */
class ShareRouteActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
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
        AlertDialog.Builder(this)
            .setTitle("Importar ruta")
            .setMessage("¿Añadir este archivo CSV a tus rutas de RiderSense-Luky?")
            .setPositiveButton("Importar") { _, _ -> startImport(uri) }
            .setNegativeButton("Cancelar") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun startImport(uri: Uri) {
        val directory = File(filesDir, "rides").apply { mkdirs() }
        if (RouteImport.routeLimitReached(directory)) {
            Toast.makeText(
                this,
                "Has alcanzado el máximo de rutas guardadas (${RouteImport.MAX_ROUTE_FILES}).",
                Toast.LENGTH_LONG
            ).show()
            finish()
            return
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val destination = uniqueFile(directory, "Ruta_recibida_$stamp.csv")
        val appContext = applicationContext
        Thread({
            val error = RouteImport.copyRouteCsv(appContext, uri, destination)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (error != null) {
                    Toast.makeText(this, "No se pudo importar la ruta: $error", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this, "Ruta recibida e importada", Toast.LENGTH_LONG).show()
                    val main = Intent(this, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
                        putExtra("imported_route", destination.absolutePath)
                    }
                    startActivity(main)
                }
                finish()
            }
        }, "RouteImport").start()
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
