package com.custom.dadtvlauncher

import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

class MainActivity : AppCompatActivity() {

    private lateinit var networkHelper: NetworkHelper
    private lateinit var appsRecyclerView: RecyclerView

    // Preferred packages for each big hero card (in priority order).
    // Customize these lists anytime as you install new movie players or streaming apps.
    private val movieApps = listOf(
        "org.jellyfin.androidtv",
        "org.xbmc.kodi",
        "com.stremio.one",
        "com.netflix.ninja",
        "com.netflix.mediaclient"
    )

    private val videoPlayers = listOf(
        "org.courville.nova",
        "org.videolan.vlc",
        "com.mxtech.videoplayer.ad",
        "com.mxtech.videoplayer.pro"
    )

    private val youtubeApps = listOf(
        "com.teamsmart.videomanager.tv", // SmartTube
        "com.google.android.youtube.tv",
        "com.google.android.youtube"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        setupNetworkPill()
        setupHeroCards()
        setupAllAppsRow()

        // Default focus lands on Movies & TV when the TV wakes up
        findViewById<View>(R.id.cardMovies).requestFocus()
    }

    override fun onResume() {
        super.onResume()
        loadInstalledApps()
    }

    override fun onBackPressed() {
        // Keep the launcher locked as home screen on Back press
    }

    private fun setupNetworkPill() {
        val pill = findViewById<View>(R.id.networkPill)
        val dot = findViewById<View>(R.id.networkDot)
        val label = findViewById<TextView>(R.id.networkLabel)

        applyFocusScale(pill, 1.04f)
        pill.setOnClickListener {
            openIntentSafe(Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_SETTINGS))
        }

        networkHelper = NetworkHelper(this) { statusText, colorRes ->
            runOnUiThread {
                label.text = statusText
                dot.setBackgroundColor(ContextCompat.getColor(this, colorRes))
            }
        }
        networkHelper.start()
    }

    private fun setupHeroCards() {
        val cardMovies = findViewById<View>(R.id.cardMovies)
        val cardPlayer = findViewById<View>(R.id.cardPlayer)
        val cardYoutube = findViewById<View>(R.id.cardYoutube)
        val cardInstaller = findViewById<View>(R.id.cardInstaller)
        val cardSettings = findViewById<View>(R.id.cardSettings)

        listOf(cardMovies, cardPlayer, cardYoutube, cardInstaller, cardSettings).forEach {
            applyFocusScale(it, 1.05f)
        }

        cardMovies.setOnClickListener { launchFirstAvailable(movieApps, "Install Jellyfin, Kodi, or Stremio via Install Apps") }
        cardPlayer.setOnClickListener { launchFirstAvailable(videoPlayers, "Install Nova Video Player or VLC via Install Apps") }
        cardYoutube.setOnClickListener { launchFirstAvailable(youtubeApps, "Install YouTube or SmartTube via Install Apps") }
        cardInstaller.setOnClickListener { startActivity(Intent(this, ApkInstallerActivity::class.java)) }
        cardSettings.setOnClickListener { openIntentSafe(Intent(Settings.ACTION_SETTINGS)) }
    }

    private fun setupAllAppsRow() {
        appsRecyclerView = findViewById(R.id.appsRecyclerView)
        appsRecyclerView.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        appsRecyclerView.setHasFixedSize(true)
        appsRecyclerView.itemAnimator = null // Zero-jank rendering on budget TV CPUs
    }

    private fun loadInstalledApps() {
        val pm = packageManager
        val discovered = linkedMapOf<String, AppEntry>()

        val categories = listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)
        for (category in categories) {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(category)
            val matches: List<ResolveInfo> = pm.queryIntentActivities(intent, 0)
            for (info in matches) {
                val pkg = info.activityInfo.packageName
                if (pkg == packageName || discovered.containsKey(pkg)) continue
                discovered[pkg] = AppEntry(
                    label = info.loadLabel(pm).toString(),
                    packageName = pkg,
                    icon = info.loadIcon(pm)
                )
            }
        }

        val sortedApps = discovered.values.sortedBy { it.label.lowercase() }
        appsRecyclerView.adapter = AppAdapter(sortedApps) { entry ->
            val launch = pm.getLeanbackLaunchIntentForPackage(entry.packageName)
                ?: pm.getLaunchIntentForPackage(entry.packageName)
            if (launch != null) {
                startActivity(launch)
            } else {
                Toast.makeText(this, "Cannot open ${entry.label}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun launchFirstAvailable(candidates: List<String>, fallbackMessage: String) {
        val pm = packageManager
        for (pkg in candidates) {
            val launch = pm.getLeanbackLaunchIntentForPackage(pkg)
                ?: pm.getLaunchIntentForPackage(pkg)
            if (launch != null) {
                startActivity(launch)
                return
            }
        }
        Toast.makeText(this, fallbackMessage, Toast.LENGTH_LONG).show()
        startActivity(Intent(this, ApkInstallerActivity::class.java))
    }

    private fun openIntentSafe(vararg intents: Intent) {
        for (intent in intents) {
            try {
                startActivity(intent)
                return
            } catch (_: Exception) {
            }
        }
        Toast.makeText(this, "Settings screen unavailable on this TV", Toast.LENGTH_SHORT).show()
    }

    private fun applyFocusScale(view: View, scale: Float) {
        view.setOnFocusChangeListener { v, hasFocus ->
            val target = if (hasFocus) scale else 1.0f
            v.animate()
                .scaleX(target)
                .scaleY(target)
                .setDuration(120)
                .start()
        }
    }

    override fun onDestroy() {
        networkHelper.stop()
        super.onDestroy()
    }

    data class AppEntry(
        val label: String,
        val packageName: String,
        val icon: Drawable
    )

    inner class AppAdapter(
        private val items: List<AppEntry>,
        private val onClick: (AppEntry) -> Unit
    ) : RecyclerView.Adapter<AppAdapter.ViewHolder>() {

        inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val icon: ImageView = view.findViewById(R.id.appIcon)
            val label: TextView = view.findViewById(R.id.appLabel)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_app_tile, parent, false)
            applyFocusScale(view, 1.06f)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val entry = items[position]
            holder.icon.setImageDrawable(entry.icon)
            holder.label.text = entry.label
            holder.itemView.setOnClickListener { onClick(entry) }
        }

        override fun getItemCount(): Int = items.size
    }
}
