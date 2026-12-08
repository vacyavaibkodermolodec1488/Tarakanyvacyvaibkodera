package com.example.tarakany

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

class MainActivity : Activity() {
    private lateinit var btn: Button
    private lateinit var info: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (24 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(pad, pad, pad, pad)
        }
        info = TextView(this).apply {
            textSize = 20f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, pad)
        }
        btn = Button(this).apply { textSize = 18f }
        root.addView(info)
        root.addView(btn)
        setContentView(root)
        btn.setOnClickListener { toggle() }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun toggle() {
        if (RoachService.running) {
            stopService(Intent(this, RoachService::class.java))
        } else {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Разреши «Поверх других приложений»", Toast.LENGTH_LONG).show()
                startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                )
                return
            }
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            }
            startForegroundService(Intent(this, RoachService::class.java))
        }
        btn.postDelayed({ refresh() }, 400)
    }

    private fun refresh() {
        val on = RoachService.running
        info.text = if (on) "Тараканы ползают 🪳" else "Тараканы спят"
        btn.text = if (on) "Выключить тараканов" else "Запустить тараканов"
    }
}

class RoachService : Service() {
    companion object {
        @Volatile
        var running = false
    }

    private var wm: WindowManager? = null
    private var view: RoachView? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val channelId = "roaches"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(channelId, "Тараканы", NotificationManager.IMPORTANCE_LOW)
        )
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, channelId)
            .setContentTitle("Тараканы ползают")
            .setContentText("Нажми, чтобы открыть и выключить")
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentIntent(pi)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }

        wm = getSystemService(WindowManager::class.java)
        view = RoachView(this)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        wm?.addView(view, lp)
        running = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        running = false
        view?.stop()
        view?.let {
            try {
                wm?.removeView(it)
            } catch (_: Exception) {
            }
        }
        view = null
        super.onDestroy()
    }
}

class RoachView(ctx: Context) : View(ctx) {
    private class Roach(
        var x: Float, var y: Float, var a: Float,
        var speed: Float, var turn: Float, var phase: Float
    )

    private val d = resources.displayMetrics.density
    private val roaches = ArrayList<Roach>()
    private var last = 0L
    private var alive = true

    private val outer = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(50, 25, 12) }
    private val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(115, 62, 24) }
    private val limb = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(40, 20, 10)
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * d
        strokeCap = Paint.Cap.ROUND
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!alive) return
            step()
            postOnAnimation(this)
        }
    }

    fun stop() {
        alive = false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        postOnAnimation(tick)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (roaches.isEmpty()) {
            repeat(12) {
                roaches.add(
                    Roach(
                        Random.nextFloat() * w,
                        Random.nextFloat() * h,
                        Random.nextFloat() * 6.28f,
                        (40f + Random.nextFloat() * 60f) * d,
                        0f,
                        Random.nextFloat() * 6f
                    )
                )
            }
        }
    }

    private fun step() {
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 0.016f else min((now - last) / 1000f, 0.05f)
        last = now
        val m = 30f * d
        for (r in roaches) {
            r.turn += (Random.nextFloat() - 0.5f) * 8f * dt
            r.turn *= (1f - 0.8f * dt)
            r.turn = r.turn.coerceIn(-1.5f, 1.5f)
            r.a += r.turn * dt
            r.x += cos(r.a) * r.speed * dt
            r.y += sin(r.a) * r.speed * dt
            r.phase += r.speed * dt / (4f * d)
            if (r.x < -m) r.x = width + m else if (r.x > width + m) r.x = -m
            if (r.y < -m) r.y = height + m else if (r.y > height + m) r.y = -m
        }
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val h = 13f * d
        for (r in roaches) {
            c.save()
            c.translate(r.x, r.y)
            c.rotate(r.a * 57.29578f)
            for (i in 0..2) {
                val lx = (i - 1) * 0.45f * h
                val s1 = sin(r.phase + i * 2.1f) * 0.35f * h
                val s2 = sin(r.phase + i * 2.1f + 3.14f) * 0.35f * h
                c.drawLine(lx, 0f, lx + s1, -0.9f * h, limb)
                c.drawLine(lx, 0f, lx + s2, 0.9f * h, limb)
            }
            val w = sin(r.phase * 0.5f) * 0.15f * h
            c.drawLine(0.8f * h, -0.1f * h, 1.6f * h, -0.6f * h + w, limb)
            c.drawLine(0.8f * h, 0.1f * h, 1.6f * h, 0.6f * h - w, limb)
            c.drawOval(-h, -0.5f * h, 0.7f * h, 0.5f * h, outer)
            c.drawOval(-0.85f * h, -0.38f * h, 0.55f * h, 0.38f * h, inner)
            c.drawCircle(0.85f * h, 0f, 0.3f * h, outer)
            c.restore()
        }
    }
}
