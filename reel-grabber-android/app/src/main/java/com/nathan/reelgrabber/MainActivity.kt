package com.nathan.reelgrabber

import android.content.ContentValues
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import kotlin.concurrent.thread
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : AppCompatActivity() {
    private val linkRe = Regex("https?://[^\\s]+")
    private lateinit var input: EditText
    private lateinit var log: TextView
    private lateinit var go: Button
    private var ready = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        input = findViewById(R.id.input)
        log = findViewById(R.id.log)
        go = findViewById(R.id.go)
        go.setOnClickListener { start(input.text.toString()) }
        val shared = intent?.getStringExtra(android.content.Intent.EXTRA_TEXT)
        if (shared != null) { input.setText(shared); start(shared) }
    }

    private fun say(s: String) = runOnUiThread { log.append(s + "\n") }

    private fun start(text: String) {
        val links = linkRe.findAll(text).map { it.value.trimEnd(',', ')', '.') }
            .flatMap { u -> u.split(Regex("(?<=.)(?=https?://)")).asSequence() }
            .distinct().map { u -> (u.hashCode().toUInt().toString(16)) to u }.toList()
        if (links.isEmpty()) { say("No links found."); return }
        go.isEnabled = false
        thread {
            try {
                if (!ready) {
                    say("Setting up (first run takes a moment)...")
                    YoutubeDL.getInstance().init(applicationContext)
                    FFmpeg.getInstance().init(applicationContext)
                    ready = true
                }
                val t0 = System.currentTimeMillis()
                val ok = AtomicInteger(0)
                val pool = Executors.newFixedThreadPool(minOf(6, links.size))
                for ((id, url) in links) pool.execute { if (grab(id, url)) ok.incrementAndGet() }
                pool.shutdown()
                pool.awaitTermination(1, TimeUnit.HOURS)
                val secs = (System.currentTimeMillis() - t0) / 1000
                say("Done: ${ok.get()}/${links.size} in ${secs}s. Files are in Downloads/ReelGrabber")
            } catch (e: Throwable) {
                say("Error: " + e.message)
            } finally {
                runOnUiThread { go.isEnabled = true }
            }
        }
    }

    private fun grab(id: String, url: String): Boolean {
        say("Downloading $id ...")
        val tmp = File(getExternalFilesDir(null), "tmp/$id").apply { deleteRecursively(); mkdirs() }
        try {
            val req = YoutubeDLRequest(url)
            req.addOption("-o", tmp.absolutePath + "/%(id)s.%(ext)s")
            req.addOption("-f", "b[ext=mp4]/b")
            req.addOption("--write-description")
            req.addOption("--no-playlist")
            req.addOption("--concurrent-fragments", "4")
            req.addOption("--no-mtime")
            YoutubeDL.getInstance().execute(req, id) { _, _, _ -> }
            tmp.listFiles()?.forEach { f ->
                val mime = if (f.extension == "mp4") "video/mp4" else "text/plain"
                val name = if (f.extension == "description") f.nameWithoutExtension + ".txt" else f.name
                save(f, name, mime)
            }
            say("Saved $id")
            return true
        } catch (e: Throwable) {
            say("Failed $id: " + e.message)
            return false
        } finally { tmp.deleteRecursively() }
    }

    private fun save(f: File, name: String, mime: String) {
        if (Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/ReelGrabber")
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
            contentResolver.openOutputStream(uri)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "ReelGrabber").apply { mkdirs() }
            f.copyTo(File(dir, name), overwrite = true)
        }
    }
}
