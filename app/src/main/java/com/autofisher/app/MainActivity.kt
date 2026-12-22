package com.autofisher.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var permAccessTv: TextView
    private lateinit var permOverlayTv: TextView

    private val captureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK && res.data != null) {
            val capIntent = Intent(this, ScreenCaptureService::class.java).apply {
                action = ScreenCaptureService.ACTION_START
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, res.resultCode)
                putExtra(ScreenCaptureService.EXTRA_DATA, res.data)
            }
            ContextCompat.startForegroundService(this, capIntent)
            startService(Intent(this, OverlayService::class.java))
            Toast.makeText(this, "Overlay aktif! Buka game lalu tekan ▶", Toast.LENGTH_LONG).show()
            moveTaskToBack(true)
        } else {
            Toast.makeText(this, "Izin rekam layar dibatalkan", Toast.LENGTH_SHORT).show()
        }
    }

    private val notifLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 48, 36, 48)
            setBackgroundColor(Color.parseColor("#0F172A"))
        }
        scroll.addView(root)

        root.addView(TextView(this).apply {
            text = "AutoFisher Real-Time"
            textSize = 24f
            setTextColor(Color.parseColor("#38BDF8"))
        })
        root.addView(TextView(this).apply {
            text = "Mancing → Tunggu → Tarik! → PD Minigame → Tutup Pop-up"
            textSize = 13f
            setTextColor(Color.parseColor("#CBD5E1"))
            setPadding(0, 6, 0, 28)
        })

        // Status izin
        permAccessTv = TextView(this).apply { textSize = 14f; setPadding(0, 8, 0, 8) }
        root.addView(permAccessTv)
        root.addView(makeButton("Buka Pengaturan Aksesibilitas", "#334155") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })

        permOverlayTv = TextView(this).apply { textSize = 14f; setPadding(0, 20, 0, 8) }
        root.addView(permOverlayTv)
        root.addView(makeButton("Izinkan Tampil di Atas Aplikasi", "#334155") {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        })

        root.addView(makeButton("▶ Mulai Auto-Fisher (Overlay)", "#16A34A", topMargin = 32) {
            if (!isAccessibilityEnabled()) {
                Toast.makeText(this, "Aktifkan layanan Aksesibilitas AutoFisher dulu", Toast.LENGTH_SHORT).show()
                return@makeButton
            }
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Aktifkan izin Overlay dulu", Toast.LENGTH_SHORT).show()
                return@makeButton
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            captureLauncher.launch(mpm.createScreenCaptureIntent())
        })

        // Pengaturan kontroler PD & timing
        root.addView(TextView(this).apply {
            text = "Tuning Kontroler & Deteksi"
            textSize = 18f
            setTextColor(Color.WHITE)
            setPadding(0, 42, 0, 12)
        })

        var cfg = AppConfig.load(this)

        addSlider(
            root,
            label = { "Durasi Tahan Lempar: ${cfg.castHoldMs} ms" },
            min = 100, max = 1000, initial = cfg.castHoldMs.toInt()
        ) { v ->
            cfg = cfg.copy(castHoldMs = v.toLong())
            AppConfig.save(this, cfg); ScreenCaptureService.config = cfg
        }

        addSlider(
            root,
            label = { "Antisipasi Ikan (Lead): ${"%.2f".format(cfg.fishLeadSec)} s" },
            min = 0, max = 25, initial = (cfg.fishLeadSec * 100).toInt()
        ) { v ->
            cfg = cfg.copy(fishLeadSec = v / 100f)
            AppConfig.save(this, cfg); ScreenCaptureService.config = cfg
        }

        addSlider(
            root,
            label = { "Rem Kotak Hijau (Brake): ${"%.2f".format(cfg.greenBrakeSec)} s" },
            min = 5, max = 35, initial = (cfg.greenBrakeSec * 100).toInt()
        ) { v ->
            cfg = cfg.copy(greenBrakeSec = v / 100f)
            AppConfig.save(this, cfg); ScreenCaptureService.config = cfg
        }

        addSlider(
            root,
            label = { "Deadband / Hysteresis: ${"%.3f".format(cfg.hysteresis)}" },
            min = 2, max = 30, initial = (cfg.hysteresis * 1000).toInt()
        ) { v ->
            cfg = cfg.copy(hysteresis = v / 1000f)
            AppConfig.save(this, cfg); ScreenCaptureService.config = cfg
        }

        addSlider(
            root,
            label = { "Ambang Gigitan (dLum): ${cfg.biteDeltaLum.toInt()}" },
            min = 10, max = 50, initial = cfg.biteDeltaLum.toInt()
        ) { v ->
            cfg = cfg.copy(biteDeltaLum = v.toFloat())
            AppConfig.save(this, cfg); ScreenCaptureService.config = cfg
        }

        root.addView(makeButton("Reset Koordinat & Parameter Default", "#D97706", topMargin = 24) {
            cfg = AppConfig()
            AppConfig.save(this, cfg)
            ScreenCaptureService.config = cfg
            Toast.makeText(this, "Dikembalikan ke default", Toast.LENGTH_SHORT).show()
            recreate()
        })

        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        val accOk = isAccessibilityEnabled()
        permAccessTv.text = "Aksesibilitas: ${if (accOk) "AKTIF" else "BELUM AKTIF"}"
        permAccessTv.setTextColor(Color.parseColor(if (accOk) "#22C55E" else "#F87171"))

        val ovOk = Settings.canDrawOverlays(this)
        permOverlayTv.text = "Izin Overlay: ${if (ovOk) "AKTIF" else "BELUM AKTIF"}"
        permOverlayTv.setTextColor(Color.parseColor(if (ovOk) "#22C55E" else "#F87171"))
    }

    private fun isAccessibilityEnabled(): Boolean {
        val expected = "$packageName/${TouchAccessibilityService::class.java.name}"
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.contains(expected)
    }

    private fun makeButton(textStr: String, hexColor: String, topMargin: Int = 8, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = textStr
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor(hexColor))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { this.topMargin = topMargin }
            setOnClickListener { onClick() }
        }
    }

    private fun addSlider(
        parent: LinearLayout,
        label: () -> String,
        min: Int,
        max: Int,
        initial: Int,
        onChange: (Int) -> Unit
    ) {
        val tv = TextView(this).apply {
            text = label()
            textSize = 13f
            setTextColor(Color.parseColor("#E2E8F0"))
            setPadding(0, 18, 0, 4)
        }
        parent.addView(tv)
        val sb = SeekBar(this).apply {
            this.max = max - min
            progress = (initial - min).coerceIn(0, this.max)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) {
                        onChange(p + min)
                        tv.text = label()
                    }
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        parent.addView(sb)
    }
}
