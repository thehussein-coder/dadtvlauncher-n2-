package com.custom.dadtvlauncher

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread

class ApkInstallerActivity : AppCompatActivity() {

    private lateinit var recyclerView: RecyclerView
    private lateinit var emptyText: TextView
    private lateinit var urlInput: EditText
    private lateinit var btnDownloadUrl: Button
    private lateinit var progressContainer: View
    private lateinit var progressStatus: TextView
    private lateinit var progressBar: ProgressBar

    @Volatile
    private var isDownloading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_apk_installer)

        recyclerView = findViewById(R.id.apkRecyclerView)
        emptyText = findViewById(R.id.emptyApkText)
        urlInput = findViewById(R.id.urlInput)
        btnDownloadUrl = findViewById(R.id.btnDownloadUrl)
        progressContainer = findViewById(R.id.progressContainer)
        progressStatus = findViewById(R.id.progressStatus)
        progressBar = findViewById(R.id.downloadProgressBar)

        recyclerView.layoutManager = LinearLayoutManager(this)

        btnDownloadUrl.setOnClickListener {
            val url = urlInput.text.toString().trim()
            if (url.startsWith("http://") || url.startsWith("https://")) {
                val guessedName = url.substringAfterLast('/').substringBefore('?')
                    .ifBlank { "downloaded_app.apk" }
                    .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
                startDownloadAndInstall(url, guessedName)
            } else {
                Toast.makeText(this, "Enter a valid http:// or https:// APK URL", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<Button>(R.id.btnJellyfin).apply {
            setOnClickListener {
                fetchGithubLatestApk("jellyfin/jellyfin-androidtv", "Jellyfin TV", preferredKeyword = "release")
            }
        }

        findViewById<Button>(R.id.btnNova).apply {
            setOnClickListener {
                fetchGithubLatestApk("nova-video-player/aos-AVP", "Nova Video Player")
            }
        }

        findViewById<Button>(R.id.btnSmartTube).apply {
            setOnClickListener {
                fetchGithubLatestApk("yuliskov/SmartTube", "SmartTube", preferredKeyword = "stable")
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshLocalApks()
    }

    private fun refreshLocalApks() {
        val apks = scanForApks()
        if (apks.isEmpty()) {
            emptyText.visibility = View.VISIBLE
            recyclerView.visibility = View.GONE
        } else {
            emptyText.visibility = View.GONE
            recyclerView.visibility = View.VISIBLE
            recyclerView.adapter = ApkAdapter(apks) { file -> installApk(file) }
        }
    }

    private fun fetchGithubLatestApk(
        repo: String,
        displayName: String,
        preferredKeyword: String? = null
    ) {
        if (isDownloading) {
            Toast.makeText(this, "Wait for the current download to finish", Toast.LENGTH_SHORT).show()
            return
        }

        if (!ensureInstallPermission()) return

        isDownloading = true
        showProgress("Checking latest $displayName release…", indeterminate = true)

        thread {
            try {
                val apiUrl = URL("https://api.github.com/repos/$repo/releases/latest")
                val conn = (apiUrl.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "DadTVLauncher")
                    connectTimeout = 15_000
                    readTimeout = 15_000
                }

                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("GitHub returned HTTP $code")
                }

                val jsonText = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()

                val assets = JSONObject(jsonText).optJSONArray("assets")
                    ?: throw IllegalStateException("No downloadable files found")

                val apkAssets = mutableListOf<Pair<String, String>>() // name -> url
                for (i in 0 until assets.length()) {
                    val obj = assets.getJSONObject(i)
                    val name = obj.optString("name")
                    val dlUrl = obj.optString("browser_download_url")
                    if (name.endsWith(".apk", ignoreCase = true) && dlUrl.isNotBlank()) {
                        apkAssets.add(name to dlUrl)
                    }
                }

                val chosen = pickBestApkForDevice(apkAssets, preferredKeyword)
                    ?: throw IllegalStateException("No compatible APK found in release")

                downloadFileWithProgress(chosen.second, chosen.first)
            } catch (e: Exception) {
                isDownloading = false
                runOnUiThread {
                    progressStatus.text = "Failed: ${e.message ?: "Network error"}"
                    progressBar.isIndeterminate = false
                    progressBar.progress = 0
                    Toast.makeText(this, "Download failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun pickBestApkForDevice(
        candidates: List<Pair<String, String>>,
        preferredKeyword: String?
    ): Pair<String, String>? {
        if (candidates.isEmpty()) return null
        val filtered = if (!preferredKeyword.isNullOrBlank()) {
            candidates.filter { it.first.contains(preferredKeyword, ignoreCase = true) }
                .ifEmpty { candidates }
        } else {
            candidates
        }

        val abis = Build.SUPPORTED_ABIS ?: emptyArray()
        for (abi in abis) {
            val match = filtered.firstOrNull { it.first.contains(abi, ignoreCase = true) }
            if (match != null) return match
        }
        return filtered.firstOrNull { it.first.contains("universal", ignoreCase = true) }
            ?: filtered.firstOrNull { !it.first.contains("x86", ignoreCase = true) }
            ?: filtered.first()
    }

    private fun startDownloadAndInstall(urlString: String, fileName: String) {
        if (isDownloading) {
            Toast.makeText(this, "A download is already in progress", Toast.LENGTH_SHORT).show()
            return
        }
        if (!ensureInstallPermission()) return

        isDownloading = true
        showProgress("Connecting to server…", indeterminate = true)

        thread {
            downloadFileWithProgress(urlString, fileName)
        }
    }

    private fun downloadFileWithProgress(urlString: String, fileName: String) {
        var connection: HttpURLConnection? = null
        try {
            var currentUrl = urlString
            var redirects = 0
            while (redirects < 5) {
                connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "DadTVLauncher")
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    connect()
                }
                val status = connection.responseCode
                if (status in 301..308) {
                    val location = connection.getHeaderField("Location") ?: break
                    connection.disconnect()
                    currentUrl = location
                    redirects++
                } else {
                    break
                }
            }

            val conn = connection ?: throw IllegalStateException("Could not open connection")
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${conn.responseCode}")
            }

            val totalBytes = conn.contentLengthLong
            val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val targetDir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: cacheDir
            val outFile = File(targetDir, safeName)

            BufferedInputStream(conn.inputStream).use { input ->
                FileOutputStream(outFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var downloaded = 0L
                    var read: Int
                    var lastUpdate = 0L

                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastUpdate > 120L) {
                            lastUpdate = now
                            val dlMb = downloaded / (1024.0 * 1024.0)
                            if (totalBytes > 0) {
                                val pct = ((downloaded * 100) / totalBytes).toInt().coerceIn(0, 100)
                                val totMb = totalBytes / (1024.0 * 1024.0)
                                runOnUiThread {
                                    progressBar.isIndeterminate = false
                                    progressBar.progress = pct
                                    progressStatus.text = String.format(
                                        Locale.US,
                                        "Downloading %s — %d%% (%.1f / %.1f MB)",
                                        safeName, pct, dlMb, totMb
                                    )
                                }
                            } else {
                                runOnUiThread {
                                    progressBar.isIndeterminate = true
                                    progressStatus.text = String.format(
                                        Locale.US,
                                        "Downloading %s — %.1f MB",
                                        safeName, dlMb
                                    )
                                }
                            }
                        }
                    }
                }
            }

            isDownloading = false
            runOnUiThread {
                progressBar.isIndeterminate = false
                progressBar.progress = 100
                progressStatus.text = "Downloaded $safeName — opening installer…"
                refreshLocalApks()
                installApk(outFile)
            }
        } catch (e: Exception) {
            isDownloading = false
            runOnUiThread {
                progressBar.isIndeterminate = false
                progressBar.progress = 0
                progressStatus.text = "Download failed: ${e.message ?: "Error"}"
                Toast.makeText(this, "Download failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        } finally {
            connection?.disconnect()
        }
    }

    private fun showProgress(message: String, indeterminate: Boolean) {
        runOnUiThread {
            progressContainer.visibility = View.VISIBLE
            progressStatus.text = message
            progressBar.isIndeterminate = indeterminate
            if (!indeterminate) progressBar.progress = 0
        }
    }

    private fun ensureInstallPermission(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            Toast.makeText(
                this,
                "Enable 'Install unknown apps' for Home, then press Back and click again",
                Toast.LENGTH_LONG
            ).show()
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:$packageName")
            )
            startActivity(settingsIntent)
            return false
        }
        return true
    }

    private fun scanForApks(): List<File> {
        val found = mutableListOf<File>()
        val roots = mutableListOf<File>()

        getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { if (it.exists()) roots.add(it) }
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (downloads != null && downloads.exists()) roots.add(downloads)

        val storageRoot = File("/storage")
        storageRoot.listFiles()?.forEach { dir ->
            if (dir.isDirectory && dir.name != "self" && dir.name != "emulated") {
                roots.add(dir)
            }
        }

        for (root in roots) {
            try {
                root.walkTopDown().maxDepth(2)
                    .filter { it.isFile && it.extension.equals("apk", ignoreCase = true) }
                    .forEach { found.add(it) }
            } catch (_: Exception) {
            }
        }

        return found.distinctBy { it.absolutePath }.sortedBy { it.name.lowercase(Locale.getDefault()) }
    }

    private fun installApk(file: File) {
        if (!ensureInstallPermission()) return

        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "Could not launch installer: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    inner class ApkAdapter(
        private val items: List<File>,
        private val onClick: (File) -> Unit
    ) : RecyclerView.Adapter<ApkAdapter.ViewHolder>() {

        inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val name: TextView = view.findViewById(R.id.apkName)
            val path: TextView = view.findViewById(R.id.apkPath)
            val size: TextView = view.findViewById(R.id.apkSize)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_apk_row, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val file = items[position]
            holder.name.text = file.name
            holder.path.text = file.parent ?: ""
            val mb = file.length() / (1024.0 * 1024.0)
            holder.size.text = String.format(Locale.US, "%.1f MB", mb)
            holder.itemView.setOnClickListener { onClick(file) }
        }

        override fun getItemCount(): Int = items.size
    }
}
