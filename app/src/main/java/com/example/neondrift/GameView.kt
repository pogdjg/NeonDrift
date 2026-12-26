package com.example.neondrift

import android.content.Context
import android.graphics.*
import android.media.AudioManager
import android.media.ToneGenerator
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.abs
import kotlin.math.min
import kotlin.random.Random

class GameView(context: Context) : SurfaceView(context), SurfaceHolder.Callback, Runnable {
    private var thread: Thread? = null
    private var isPlaying = false
    private var screenWidth = 0
    private var screenHeight = 0

    private val prefs = context.getSharedPreferences("NeonDriftPrefs", Context.MODE_PRIVATE)
    private var highScore = prefs.getInt("highScore", 0)
    private var selectedSkin = prefs.getInt("skin", 0)
    private var soundEnabled = prefs.getBoolean("sound", true)

    private var toneGen: ToneGenerator? = try {
        ToneGenerator(AudioManager.STREAM_MUSIC, 65)
    } catch (e: Exception) { null }

    private enum class State { MENU, PLAYING, GAME_OVER }
    private var gameState = State.MENU

    // إعدادات الشارع
    private var roadLeft = 80f
    private var roadRight = 0f
    private var roadWidth = 0f
    private var roadOffset = 0f

    // اللاعب
    private var playerX = 0f
    private var playerY = 0f
    private var targetX = 0f
    private var playerAngle = 0f
    private val carW = 104f
    private val carH = 196f

    // الميكانيكيات
    private var speed = 22f
    private var baseSpeed = 22f
    private var nitro = 100f
    private var isNitroActive = false
    private var hasShield = false
    private var score = 0
    private var combo = 1
    private var comboTimer = 0
    private var frameCount = 0
    private var shakeTime = 0f

    // نصوص طائرة (Floating Texts) مثل CLOSE! +50
    private data class FloatingText(var x: Float, var y: Float, val text: String, val color: Int, var life: Float)
    private data class Enemy(var x: Float, var y: Float, val speedMult: Float, val color: Int, var nearMissed: Boolean = false)
    private data class Item(var x: Float, var y: Float, val type: Int) // 0 = Nitro Orb, 1 = Shield, 2 = Coin
    private data class Particle(var x: Float, var y: Float, var vx: Float, var vy: Float, var life: Float, val color: Int, val size: Float)
    private data class SkidMark(var x: Float, var y: Float, var alpha: Int)
    private data class Building(val left: Boolean, var y: Float, val w: Float, val h: Float, val color: Int)
    private data class SpeedLine(var x: Float, var y: Float, val len: Float)

    private val enemies = mutableListOf<Enemy>()
    private val items = mutableListOf<Item>()
    private val particles = mutableListOf<Particle>()
    private val skidMarks = mutableListOf<SkidMark>()
    private val floatingTexts = mutableListOf<FloatingText>()
    private val buildings = mutableListOf<Building>()
    private val speedLines = mutableListOf<SpeedLine>()

    private var spawnEnemyTimer = 0
    private var spawnItemTimer = 0

    // الألوان
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val neonCyan = Color.parseColor("#00F5FF")
    private val neonPink = Color.parseColor("#FF2A85")
    private val neonYellow = Color.parseColor("#FFE600")
    private val neonGreen = Color.parseColor("#00FF87")
    private val neonOrange = Color.parseColor("#FF7B00")
    private val skinColors = listOf(neonPink, neonCyan, neonGreen, neonYellow)
    private val skinNames = listOf("CYBER PINK", "ELECTRIC BLUE", "MATRIX GREEN", "SOLAR GOLD")
    private val enemyColors = listOf(Color.parseColor("#FF5400"), Color.parseColor("#9B5DE5"), Color.parseColor("#F15BB5"), Color.parseColor("#00BBF9"))

    init {
        holder.addCallback(this)
    }

    private fun playSfx(tone: Int, durationMs: Int) {
        if (!soundEnabled) return
        try { toneGen?.startTone(tone, durationMs) } catch (_: Exception) {}
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        screenWidth = width
        screenHeight = height
        roadLeft = screenWidth * 0.11f
        roadRight = screenWidth * 0.89f
        roadWidth = roadRight - roadLeft
        initEnvironment()
        resetPositions()
        isPlaying = true
        thread = Thread(this)
        thread?.start()
    }

    private fun initEnvironment() {
        buildings.clear()
        for (i in 0..10) {
            val y = i * (screenHeight / 5f)
            buildings.add(Building(true, y, roadLeft - 14f, Random.nextFloat() * 140f + 100f, Color.parseColor("#180A30")))
            buildings.add(Building(false, y + 60f, screenWidth - roadRight - 14f, Random.nextFloat() * 140f + 100f, Color.parseColor("#180A30")))
        }
        speedLines.clear()
        for (i in 0..18) {
            speedLines.add(SpeedLine(Random.nextFloat() * screenWidth, Random.nextFloat() * screenHeight, Random.nextFloat() * 90f + 50f))
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        screenWidth = width
        screenHeight = height
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        isPlaying = false
        try { thread?.join() } catch (_: InterruptedException) {}
    }

    private fun resetPositions() {
        playerX = screenWidth / 2f
        targetX = playerX
        playerY = screenHeight - carH - 150f
        playerAngle = 0f
        enemies.clear()
        items.clear()
        particles.clear()
        skidMarks.clear()
        floatingTexts.clear()
        score = 0
        combo = 1
        comboTimer = 0
        baseSpeed = 23f
        speed = baseSpeed
        nitro = 100f
        hasShield = false
        isNitroActive = false
        shakeTime = 0f
    }

    override fun run() {
        while (isPlaying) {
            if (!holder.surface.isValid) continue
            update()
            draw()
            try { Thread.sleep(16) } catch (_: InterruptedException) {}
        }
    }

    private fun update() {
        frameCount++
        if (shakeTime > 0f) shakeTime -= 0.08f
        if (comboTimer > 0) {
            comboTimer--
            if (comboTimer == 0) combo = 1
        }

        val visualSpeed = if (gameState == State.PLAYING) speed else 14f
        roadOffset = (roadOffset + visualSpeed) % 160f

        // تحريك المباني على الجوانب
        for (b in buildings) {
            b.y += visualSpeed * 0.6f
            if (b.y > screenHeight) b.y = -b.h
        }

        // خطوط السرعة وقت النايترو
        for (l in speedLines) {
            l.y += visualSpeed * 1.9f
            if (l.y > screenHeight) {
                l.y = -l.len
                l.x = Random.nextFloat() * screenWidth
            }
        }

        val pIt = particles.iterator()
        while (pIt.hasNext()) {
            val p = pIt.next()
            p.x += p.vx; p.y += p.vy; p.life -= 0.04f
            if (p.life <= 0f) pIt.remove()
        }

        val sIt = skidMarks.iterator()
        while (sIt.hasNext()) {
            val s = sIt.next()
            s.y += visualSpeed; s.alpha -= 6
            if (s.alpha <= 0 || s.y > screenHeight) sIt.remove()
        }

        val fIt = floatingTexts.iterator()
        while (fIt.hasNext()) {
            val f = fIt.next()
            f.y -= 3.5f; f.life -= 0.025f
            if (f.life <= 0f) fIt.remove()
        }

        if (gameState != State.PLAYING) return

        // حركة السيارة + الدرفت
        val dx = targetX - playerX
        playerX += dx * 0.23f
        val minX = roadLeft + carW / 2f + 12f
        val maxX = roadRight - carW / 2f - 12f
        if (playerX < minX) playerX = minX
        if (playerX > maxX) playerX = maxX

        val desiredAngle = (dx * 0.36f).coerceIn(-24f, 24f)
        playerAngle += (desiredAngle - playerAngle) * 0.25f

        val playerColor = skinColors[selectedSkin]
        if (abs(playerAngle) > 5f) {
            skidMarks.add(SkidMark(playerX - 30f, playerY + carH * 0.35f, 120))
            skidMarks.add(SkidMark(playerX + 30f, playerY + carH * 0.35f, 120))
            if (frameCount % 2 == 0) {
                particles.add(Particle(playerX + (if (playerAngle > 0) -32f else 32f), playerY + carH * 0.45f,
                    Random.nextFloat() * 4f - 2f, speed * 0.3f, 0.7f, playerColor, 10f))
            }
        }

        // النايترو
        if (isNitroActive && nitro > 0f) {
            nitro = (nitro - 1.1f).coerceAtLeast(0f)
            speed = baseSpeed * 1.8f
            particles.add(Particle(playerX + Random.nextFloat() * 22f - 11f, playerY + carH * 0.5f,
                Random.nextFloat() * 4f - 2f, 20f, 0.6f, if (frameCount % 2 == 0) neonCyan else Color.WHITE, 14f))
            if (nitro <= 0f) isNitroActive = false
        } else {
            speed += (baseSpeed - speed) * 0.1f
            nitro = (nitro + 0.12f).coerceAtMost(100f)
        }

        // توليد سيارات
        spawnEnemyTimer++
        val spawnInterval = (40 - (score / 200)).coerceAtLeast(16)
        if (spawnEnemyTimer >= spawnInterval) {
            spawnEnemyTimer = 0
            val laneCount = 3
            val laneW = roadWidth / laneCount
            val lane = Random.nextInt(laneCount)
            val ex = roadLeft + lane * laneW + laneW / 2f
            enemies.add(Enemy(ex, -carH, Random.nextFloat() * 0.25f + 0.58f, enemyColors.random()))
        }

        // توليد عناصر (Nitro, Shield, Coins)
        spawnItemTimer++
        if (spawnItemTimer > 85) {
            spawnItemTimer = 0
            val ix = roadLeft + 55f + Random.nextFloat() * (roadWidth - 110f)
            val r = Random.nextInt(10)
            val type = when {
                r == 0 && !hasShield -> 1 // Shield
                r < 4 -> 0 // Nitro
                else -> 2 // Coin
            }
            items.add(Item(ix, -40f, type))
        }

        // تحديث السيارات + فحص التجاوز القريب (Near Miss) والتصادم
        val eIt = enemies.iterator()
        while (eIt.hasNext()) {
            val e = eIt.next()
            e.y += speed * e.speedMult

            val hit = abs(playerX - e.x) < carW * 0.70f && abs(playerY - e.y) < carH * 0.76f
            if (hit) {
                if (hasShield) {
                    hasShield = false
                    shakeTime = 0.7f
                    playSfx(ToneGenerator.TONE_PROP_BEEP2, 120)
                    floatingTexts.add(FloatingText(playerX, playerY - 80f, "SHIELD SAVED!", neonCyan, 1.2f))
                    for (i in 0..18) {
                        particles.add(Particle(e.x, e.y, Random.nextFloat() * 20f - 10f, Random.nextFloat() * 20f - 10f, 1.0f, neonCyan, 14f))
                    }
                    eIt.remove()
                    continue
                } else {
                    triggerCrash()
                    return
                }
            }

            // Near Miss Combo
            if (!e.nearMissed && e.y > playerY - carH * 0.2f && e.y < playerY + carH * 0.6f) {
                if (abs(playerX - e.x) < carW * 1.45f) {
                    e.nearMissed = true
                    combo = (combo + 1).coerceAtMost(5)
                    comboTimer = 180
                    val bonus = 50 * combo
                    addScore(bonus)
                    playSfx(ToneGenerator.TONE_PROP_ACK, 80)
                    floatingTexts.add(FloatingText(playerX, playerY - 90f, "CLOSE! +$bonus", neonYellow, 1.0f))
                }
            }

            if (e.y > screenHeight + carH) {
                eIt.remove()
                addScore(if (isNitroActive) 20 else 10)
            }
        }

        // تحديث العناصر
        val iIt = items.iterator()
        while (iIt.hasNext()) {
            val item = iIt.next()
            item.y += speed * 0.85f
            if (abs(playerX - item.x) < carW * 0.75f && abs(playerY - item.y) < carH * 0.6f) {
                when (item.type) {
                    0 -> { // Nitro
                        nitro = (nitro + 35f).coerceAtMost(100f)
                        addScore(25)
                        floatingTexts.add(FloatingText(item.x, item.y, "+NITRO", neonCyan, 0.9f))
                        playSfx(ToneGenerator.TONE_SUP_PIP, 90)
                    }
                    1 -> { // Shield
                        hasShield = true
                        floatingTexts.add(FloatingText(item.x, item.y, "SHIELD ON!", neonGreen, 1.1f))
                        playSfx(ToneGenerator.TONE_PROP_BEEP, 120)
                    }
                    2 -> { // Coin
                        val pts = 40 * combo
                        addScore(pts)
                        floatingTexts.add(FloatingText(item.x, item.y, "+$pts", neonYellow, 0.8f))
                        playSfx(ToneGenerator.TONE_PROP_ACK, 60)
                    }
                }
                for (i in 0..8) {
                    val col = if (item.type == 1) neonGreen else if (item.type == 2) neonYellow else neonCyan
                    particles.add(Particle(item.x, item.y, Random.nextFloat() * 14f - 7f, Random.nextFloat() * 14f - 7f, 0.8f, col, 11f))
                }
                iIt.remove()
            } else if (item.y > screenHeight + 50f) {
                iIt.remove()
            }
        }
    }

    private fun addScore(pts: Int) {
        score += pts
        if (score > highScore) {
            highScore = score
            prefs.edit().putInt("highScore", highScore).apply()
        }
        baseSpeed = min(46f, 23f + score / 220f)
    }

    private fun triggerCrash() {
        gameState = State.GAME_OVER
        isNitroActive = false
        shakeTime = 1.4f
        playSfx(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 300)
        for (i in 0..40) {
            particles.add(Particle(
                playerX, playerY,
                Random.nextFloat() * 28f - 14f,
                Random.nextFloat() * 28f - 14f,
                1.3f,
                if (i % 2 == 0) skinColors[selectedSkin] else neonOrange,
                Random.nextFloat() * 16f + 8f
            ))
        }
    }

    private fun draw() {
        val canvas: Canvas = holder.lockCanvas() ?: return
        try {
            canvas.save()
            if (shakeTime > 0f) {
                canvas.translate((Random.nextFloat() - 0.5f) * 38f * shakeTime, (Random.nextFloat() - 0.5f) * 38f * shakeTime)
            }

            // خلفية ليلية
            paint.shader = LinearGradient(0f, 0f, 0f, screenHeight.toFloat(),
                Color.parseColor("#080114"), Color.parseColor("#1B0436"), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, screenWidth.toFloat(), screenHeight.toFloat(), paint)
            paint.shader = null

            // رسم المباني على الجوانب
            for (b in buildings) {
                paint.color = b.color
                val bx = if (b.left) 0f else roadRight + 14f
                canvas.drawRect(bx, b.y, bx + b.w, b.y + b.h, paint)
                paint.color = Color.argb(60, 0, 245, 255)
                canvas.drawRect(bx + 8f, b.y + 18f, bx + b.w - 8f, b.y + 26f, paint)
            }

            // الشارع
            paint.color = Color.parseColor("#120926")
            canvas.drawRect(roadLeft, 0f, roadRight, screenHeight.toFloat(), paint)

            // حواف الشارع المخططة
            val curbW = 14f
            var cy = roadOffset - 160f
            var toggle = true
            while (cy < screenHeight) {
                paint.color = if (toggle) skinColors[selectedSkin] else Color.parseColor("#2A1B4E")
                canvas.drawRect(roadLeft - curbW, cy, roadLeft, cy + 80f, paint)
                canvas.drawRect(roadRight, cy, roadRight + curbW, cy + 80f, paint)
                cy += 80f
                toggle = !toggle
            }

            // خطوط المسارات
            paint.color = Color.argb(135, 0, 245, 255)
            paint.strokeWidth = 6f
            val lane1 = roadLeft + roadWidth / 3f
            val lane2 = roadLeft + (roadWidth * 2f) / 3f
            var ly = roadOffset - 160f
            while (ly < screenHeight) {
                canvas.drawLine(lane1, ly, lane1, ly + 80f, paint)
                canvas.drawLine(lane2, ly, lane2, ly + 80f, paint)
                ly += 160f
            }

            // خطوط أثر التايرات
            for (s in skidMarks) {
                val c = skinColors[selectedSkin]
                paint.color = Color.argb(s.alpha, Color.red(c), Color.green(c), Color.blue(c))
                canvas.drawCircle(s.x, s.y, 7f, paint)
            }

            // العناصر (Nitro, Shield, Coins)
            for (item in items) {
                when (item.type) {
                    0 -> { // Nitro
                        paint.color = Color.argb(90, 0, 245, 255)
                        canvas.drawCircle(item.x, item.y, 38f, paint)
                        paint.color = neonCyan
                        canvas.drawCircle(item.x, item.y, 20f, paint)
                        paint.color = Color.WHITE
                        canvas.drawCircle(item.x, item.y, 9f, paint)
                    }
                    1 -> { // Shield
                        paint.color = Color.argb(90, 0, 255, 135)
                        canvas.drawCircle(item.x, item.y, 40f, paint)
                        paint.color = neonGreen
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = 6f
                        canvas.drawCircle(item.x, item.y, 24f, paint)
                        paint.style = Paint.Style.FILL
                    }
                    2 -> { // Coin
                        paint.color = Color.argb(90, 255, 230, 0)
                        canvas.drawCircle(item.x, item.y, 34f, paint)
                        paint.color = neonYellow
                        canvas.drawCircle(item.x, item.y, 18f, paint)
                        paint.color = Color.parseColor("#B58900")
                        canvas.drawCircle(item.x, item.y, 10f, paint)
                    }
                }
            }

            // سيارات الخصوم
            for (e in enemies) {
                drawDetailedCar(canvas, e.x, e.y, 0f, e.color, isPlayer = false)
            }

            // سيارة اللاعب
            if (gameState != State.GAME_OVER) {
                drawDetailedCar(canvas, playerX, playerY, playerAngle, skinColors[selectedSkin], isPlayer = true)
                if (hasShield) {
                    paint.color = Color.argb(70, 0, 255, 135)
                    canvas.drawCircle(playerX, playerY, carH * 0.62f, paint)
                    paint.color = neonGreen
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 6f
                    canvas.drawCircle(playerX, playerY, carH * 0.62f, paint)
                    paint.style = Paint.Style.FILL
                }
            }

            // الجزيئات
            for (p in particles) {
                paint.color = Color.argb((p.life * 255).toInt().coerceIn(0, 255),
                    Color.red(p.color), Color.green(p.color), Color.blue(p.color))
                canvas.drawCircle(p.x, p.y, p.size * p.life, paint)
            }

            // خطوط السرعة وقت النايترو
            if (isNitroActive && gameState == State.PLAYING) {
                paint.color = Color.argb(140, 255, 255, 255)
                paint.strokeWidth = 4f
                for (l in speedLines) {
                    canvas.drawLine(l.x, l.y, l.x, l.y + l.len, paint)
                }
            }

            // النصوص الطائرة
            paint.textAlign = Paint.Align.CENTER
            paint.isFakeBoldText = true
            for (f in floatingTexts) {
                paint.textSize = 42f
                paint.color = Color.argb((f.life * 255).toInt().coerceIn(0, 255),
                    Color.red(f.color), Color.green(f.color), Color.blue(f.color))
                canvas.drawText(f.text, f.x, f.y, paint)
            }

            drawUI(canvas)
            canvas.restore()
        } finally {
            holder.unlockCanvasAndPost(canvas)
        }
    }

    private fun drawDetailedCar(canvas: Canvas, cx: Float, cy: Float, angle: Float, bodyColor: Int, isPlayer: Boolean) {
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(angle)
        val hw = carW / 2f; val hh = carH / 2f

        paint.color = Color.argb(115, 0, 0, 0)
        canvas.drawRoundRect(-hw + 8f, -hh + 12f, hw + 8f, hh + 12f, 24f, 24f, paint)

        if (isPlayer) {
            paint.shader = LinearGradient(0f, -hh, 0f, -hh - 270f,
                Color.argb(120, 0, 245, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            val beam = Path().apply {
                moveTo(-hw + 14f, -hh); lineTo(-hw - 48f, -hh - 270f)
                lineTo(hw + 48f, -hh - 270f); lineTo(hw - 14f, -hh); close()
            }
            canvas.drawPath(beam, paint); paint.shader = null
        }

        paint.color = Color.parseColor("#0B0B10")
        canvas.drawRoundRect(-hw - 8f, -hh + 26f, -hw + 6f, -hh + 66f, 6f, 6f, paint)
        canvas.drawRoundRect(hw - 6f, -hh + 26f, hw + 8f, -hh + 66f, 6f, 6f, paint)
        canvas.drawRoundRect(-hw - 8f, hh - 66f, -hw + 6f, hh - 26f, 6f, 6f, paint)
        canvas.drawRoundRect(hw - 6f, hh - 66f, hw + 8f, hh - 26f, 6f, 6f, paint)

        paint.color = bodyColor
        canvas.drawRoundRect(-hw, -hh, hw, hh, 24f, 24f, paint)
        paint.color = Color.argb(190, 255, 255, 255)
        canvas.drawRect(-7f, -hh + 6f, 7f, hh - 6f, paint)

        paint.color = Color.parseColor("#11172A")
        canvas.drawRoundRect(-hw + 14f, -hh + 44f, hw - 14f, -hh + 88f, 12f, 12f, paint)
        canvas.drawRoundRect(-hw + 18f, hh - 68f, hw - 18f, hh - 34f, 10f, 10f, paint)

        paint.color = Color.argb(120, 0, 0, 0)
        canvas.drawRoundRect(-hw + 18f, -hh + 88f, hw - 18f, hh - 68f, 8f, 8f, paint)

        paint.color = if (isPlayer) Color.WHITE else neonYellow
        canvas.drawRoundRect(-hw + 12f, -hh + 4f, -hw + 32f, -hh + 14f, 4f, 4f, paint)
        canvas.drawRoundRect(hw - 32f, -hh + 4f, hw - 12f, -hh + 14f, 4f, 4f, paint)

        paint.color = Color.parseColor("#FF0033")
        canvas.drawRoundRect(-hw + 10f, hh - 14f, -hw + 34f, hh - 4f, 4f, 4f, paint)
        canvas.drawRoundRect(hw - 34f, hh - 14f, hw - 10f, hh - 4f, 4f, 4f, paint)

        if (isPlayer) {
            paint.color = neonCyan
            canvas.drawRoundRect(-hw - 6f, hh - 26f, hw + 6f, hh - 12f, 6f, 6f, paint)
        }
        canvas.restore()
    }

    private fun drawUI(canvas: Canvas) {
        if (gameState == State.PLAYING) {
            paint.color = Color.WHITE
            paint.textSize = 52f
            paint.isFakeBoldText = true
            paint.textAlign = Paint.Align.LEFT
            canvas.drawText("SCORE: $score", 40f, 85f, paint)

            paint.color = neonYellow
            paint.textSize = 32f
            canvas.drawText("BEST: $highScore  x$combo", 40f, 130f, paint)

            // شريط النايترو
            val barW = 260f; val barH = 26f
            val barX = screenWidth - barW - 40f; val barY = 60f
            paint.color = Color.argb(120, 255, 255, 255)
            canvas.drawRoundRect(barX, barY, barX + barW, barY + barH, 13f, 13f, paint)
            paint.color = if (isNitroActive) skinColors[selectedSkin] else neonCyan
            canvas.drawRoundRect(barX, barY, barX + barW * (nitro / 100f), barY + barH, 13f, 13f, paint)

            paint.color = Color.WHITE
            paint.textSize = 26f
            paint.textAlign = Paint.Align.RIGHT
            canvas.drawText(if (isNitroActive) "NITRO ON!" else "NITRO", screenWidth - 40f, barY + barH + 34f, paint)

            // زر نايترو شفاف
            val btnR = 78f; val btnX = screenWidth - 118f; val btnY = screenHeight - 135f
            paint.color = if (isNitroActive) Color.argb(180, 255, 42, 133) else Color.argb(95, 0, 245, 255)
            canvas.drawCircle(btnX, btnY, btnR, paint)
            paint.color = Color.WHITE
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = 30f
            canvas.drawText("NOS", btnX, btnY + 11f, paint)
        } else if (gameState == State.MENU) {
            paint.color = Color.argb(170, 8, 1, 20)
            canvas.drawRect(0f, 0f, screenWidth.toFloat(), screenHeight.toFloat(), paint)

            paint.textAlign = Paint.Align.CENTER
            paint.color = neonCyan
            paint.textSize = 112f
            paint.isFakeBoldText = true
            canvas.drawText("NEON DRIFT", screenWidth / 2f, screenHeight * 0.25f, paint)

            paint.color = skinColors[selectedSkin]
            paint.textSize = 40f
            canvas.drawText("V3.0 ULTRA EDITION", screenWidth / 2f, screenHeight * 0.31f, paint)

            // معاينة السيارة بالكراج
            drawDetailedCar(canvas, screenWidth / 2f, screenHeight * 0.48f, -8f, skinColors[selectedSkin], isPlayer = true)
            paint.color = skinColors[selectedSkin]
            paint.textSize = 36f
            canvas.drawText("<  ${skinNames[selectedSkin]}  >", screenWidth / 2f, screenHeight * 0.61f, paint)

            // زر البدء
            val bw = 440f; val bh = 118f
            val bx = screenWidth / 2f - bw / 2f; val by = screenHeight * 0.68f
            paint.color = skinColors[selectedSkin]
            canvas.drawRoundRect(bx, by, bx + bw, by + bh, 59f, 59f, paint)
            paint.color = Color.WHITE
            paint.textSize = 52f
            canvas.drawText("RACE NOW", screenWidth / 2f, by + 76f, paint)

            paint.color = neonYellow
            paint.textSize = 34f
            canvas.drawText("BEST: $highScore  |  SFX: ${if (soundEnabled) "ON" else "OFF"}", screenWidth / 2f, by + 185f, paint)
        } else if (gameState == State.GAME_OVER) {
            paint.color = Color.argb(180, 8, 1, 20)
            canvas.drawRect(0f, 0f, screenWidth.toFloat(), screenHeight.toFloat(), paint)

            paint.textAlign = Paint.Align.CENTER
            paint.color = neonPink
            paint.textSize = 100f
            paint.isFakeBoldText = true
            canvas.drawText("CRASHED!", screenWidth / 2f, screenHeight * 0.35f, paint)

            paint.color = Color.WHITE
            paint.textSize = 54f
            canvas.drawText("SCORE: $score", screenWidth / 2f, screenHeight * 0.45f, paint)
            paint.color = neonYellow
            paint.textSize = 42f
            canvas.drawText("BEST: $highScore", screenWidth / 2f, screenHeight * 0.51f, paint)

            val bw = 420f; val bh = 120f
            val bx = screenWidth / 2f - bw / 2f; val by = screenHeight * 0.60f
            paint.color = neonCyan
            canvas.drawRoundRect(bx, by, bx + bw, by + bh, 60f, 60f, paint)
            paint.color = Color.parseColor("#0A0118")
            paint.textSize = 50f
            canvas.drawText("RETRY", screenWidth / 2f, by + 78f, paint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (gameState == State.MENU && action == MotionEvent.ACTION_DOWN) {
            val ty = event.y
            // تغيير لون السيارة عند الضغط في منطقة الكراج
            if (ty > screenHeight * 0.38f && ty < screenHeight * 0.64f) {
                selectedSkin = (selectedSkin + 1) % skinColors.size
                prefs.edit().putInt("skin", selectedSkin).apply()
                playSfx(ToneGenerator.TONE_PROP_BEEP, 50)
                return true
            }
            // تشغيل/كتم الصوت عند الضغط أسفل الشاشة
            if (ty > screenHeight * 0.80f) {
                soundEnabled = !soundEnabled
                prefs.edit().putBoolean("sound", soundEnabled).apply()
                return true
            }
            resetPositions()
            gameState = State.PLAYING
            return true
        }
        if (gameState == State.GAME_OVER && action == MotionEvent.ACTION_DOWN) {
            resetPositions()
            gameState = State.PLAYING
            return true
        }

        var hitNitro = false
        for (i in 0 until event.pointerCount) {
            val px = event.getX(i); val py = event.getY(i)
            if (px > screenWidth - 220f && py > screenHeight - 240f) {
                if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_POINTER_UP) hitNitro = true
            } else if (action != MotionEvent.ACTION_UP) {
                targetX = px
            }
        }
        isNitroActive = hitNitro && nitro > 0f
        return true
    }
}
