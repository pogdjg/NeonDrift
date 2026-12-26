package com.example.neondrift

import android.content.Context
import android.graphics.*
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

    // حالات اللعبة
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

    // نظام النايترو والسرعة
    private var speed = 22f
    private var baseSpeed = 22f
    private var nitro = 100f
    private var isNitroActive = false
    private var score = 0
    private var frameCount = 0

    // اهتزاز الشاشة
    private var shakeTime = 0f

    // كيانات اللعبة
    private data class Enemy(var x: Float, var y: Float, val speedMult: Float, val color: Int, val type: Int)
    private data class Orb(var x: Float, var y: Float)
    private data class Particle(var x: Float, var y: Float, var vx: Float, var vy: Float, var life: Float, val color: Int, val size: Float)
    private data class SkidMark(var x: Float, var y: Float, var alpha: Int)

    private val enemies = mutableListOf<Enemy>()
    private val orbs = mutableListOf<Orb>()
    private val particles = mutableListOf<Particle>()
    private val skidMarks = mutableListOf<SkidMark>()
    private var spawnEnemyTimer = 0
    private var spawnOrbTimer = 0

    // فرش الرسم (Paints)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val neonCyan = Color.parseColor("#00F5FF")
    private val neonPink = Color.parseColor("#FF2A85")
    private val neonYellow = Color.parseColor("#FFE600")
    private val neonPurple = Color.parseColor("#B5179E")
    private val neonOrange = Color.parseColor("#FF7B00")
    private val enemyColors = listOf(neonYellow, Color.parseColor("#00FF87"), Color.parseColor("#FF5400"), Color.parseColor("#7209B7"))

    init {
        holder.addCallback(this)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        screenWidth = width
        screenHeight = height
        roadLeft = screenWidth * 0.08f
        roadRight = screenWidth * 0.92f
        roadWidth = roadRight - roadLeft
        resetPositions()
        isPlaying = true
        thread = Thread(this)
        thread?.start()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        screenWidth = width
        screenHeight = height
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        isPlaying = false
        try { thread?.join() } catch (e: InterruptedException) {}
    }

    private fun resetPositions() {
        playerX = screenWidth / 2f
        targetX = playerX
        playerY = screenHeight - carH - 140f
        playerAngle = 0f
        enemies.clear()
        orbs.clear()
        particles.clear()
        skidMarks.clear()
        score = 0
        baseSpeed = 22f
        speed = baseSpeed
        nitro = 100f
        isNitroActive = false
        shakeTime = 0f
    }

    override fun run() {
        while (isPlaying) {
            if (!holder.surface.isValid) continue
            update()
            draw()
            try { Thread.sleep(16) } catch (e: InterruptedException) {}
        }
    }

    private fun update() {
        frameCount++
        if (shakeTime > 0f) shakeTime -= 0.08f

        // تحريك الشارع بالخلفية حتى بالقائمة
        val visualSpeed = if (gameState == State.PLAYING) speed else 14f
        roadOffset = (roadOffset + visualSpeed) % 160f

        // تحديث الجزيئات (Particles)
        val pIt = particles.iterator()
        while (pIt.hasNext()) {
            val p = pIt.next()
            p.x += p.vx
            p.y += p.vy
            p.life -= 0.04f
            if (p.life <= 0f) pIt.remove()
        }

        // تحديث أثر التايرات
        val sIt = skidMarks.iterator()
        while (sIt.hasNext()) {
            val s = sIt.next()
            s.y += visualSpeed
            s.alpha -= 6
            if (s.alpha <= 0 || s.y > screenHeight) sIt.remove()
        }

        if (gameState != State.PLAYING) return

        // حركة السيارة + زاوية الدرفت
        val dx = targetX - playerX
        playerX += dx * 0.22f
        val minX = roadLeft + carW / 2f + 12f
        val maxX = roadRight - carW / 2f - 12f
        if (playerX < minX) playerX = minX
        if (playerX > maxX) playerX = maxX

        val desiredAngle = (dx * 0.35f).coerceIn(-22f, 22f)
        playerAngle += (desiredAngle - playerAngle) * 0.25f

        // أثر درفت إذا كان الميلان قوي
        if (abs(playerAngle) > 5f) {
            skidMarks.add(SkidMark(playerX - 30f, playerY + carH * 0.35f, 120))
            skidMarks.add(SkidMark(playerX + 30f, playerY + carH * 0.35f, 120))
            if (frameCount % 2 == 0) {
                particles.add(Particle(playerX + (if (playerAngle > 0) -32f else 32f), playerY + carH * 0.45f,
                    Random.nextFloat() * 4f - 2f, speed * 0.3f, 0.7f, neonPink, 10f))
            }
        }

        // إدارة النايترو
        if (isNitroActive && nitro > 0f) {
            nitro = (nitro - 1.2f).coerceAtLeast(0f)
            speed = baseSpeed * 1.75f
            particles.add(Particle(playerX + Random.nextFloat() * 20f - 10f, playerY + carH * 0.5f,
                Random.nextFloat() * 4f - 2f, 18f, 0.6f, if (frameCount % 2 == 0) neonCyan else Color.WHITE, 14f))
            if (nitro <= 0f) isNitroActive = false
        } else {
            speed += (baseSpeed - speed) * 0.1f
            nitro = (nitro + 0.1f).coerceAtMost(100f)
        }

        // توليد سيارات الخصوم
        spawnEnemyTimer++
        val spawnInterval = (42 - (score / 150)).coerceAtLeast(18)
        if (spawnEnemyTimer >= spawnInterval) {
            spawnEnemyTimer = 0
            val laneCount = 3
            val laneW = roadWidth / laneCount
            val lane = Random.nextInt(laneCount)
            val ex = roadLeft + lane * laneW + laneW / 2f
            val color = enemyColors.random()
            enemies.add(Enemy(ex, -carH, Random.nextFloat() * 0.25f + 0.6f, color, Random.nextInt(2)))
        }

        // توليد كرات الطاقة (Nitro Orbs)
        spawnOrbTimer++
        if (spawnOrbTimer > 110) {
            spawnOrbTimer = 0
            val ox = roadLeft + 60f + Random.nextFloat() * (roadWidth - 120f)
            orbs.add(Orb(ox, -40f))
        }

        // تحديث السيارات وفحص التصادم
        val eIt = enemies.iterator()
        while (eIt.hasNext()) {
            val e = eIt.next()
            e.y += speed * e.speedMult

            if (abs(playerX - e.x) < carW * 0.72f && abs(playerY - e.y) < carH * 0.78f) {
                triggerCrash()
                return
            }
            if (e.y > screenHeight + carH) {
                eIt.remove()
                score += if (isNitroActive) 20 else 10
                if (score > highScore) {
                    highScore = score
                    prefs.edit().putInt("highScore", highScore).apply()
                }
                baseSpeed = min(42f, 22f + score / 180f)
            }
        }

        // تحديث كرات الطاقة
        val oIt = orbs.iterator()
        while (oIt.hasNext()) {
            val o = oIt.next()
            o.y += speed * 0.85f
            if (abs(playerX - o.x) < carW * 0.75f && abs(playerY - o.y) < carH * 0.6f) {
                nitro = (nitro + 30f).coerceAtMost(100f)
                score += 25
                for (i in 0..10) {
                    particles.add(Particle(o.x, o.y, Random.nextFloat() * 14f - 7f, Random.nextFloat() * 14f - 7f, 0.9f, neonCyan, 12f))
                }
                oIt.remove()
            } else if (o.y > screenHeight + 50f) {
                oIt.remove()
            }
        }
    }

    private fun triggerCrash() {
        gameState = State.GAME_OVER
        isNitroActive = false
        shakeTime = 1.2f
        for (i in 0..35) {
            particles.add(Particle(
                playerX, playerY,
                Random.nextFloat() * 26f - 13f,
                Random.nextFloat() * 26f - 13f,
                1.2f,
                if (i % 2 == 0) neonPink else neonOrange,
                Random.nextFloat() * 16f + 8f
            ))
        }
    }

    private fun draw() {
        val canvas: Canvas = holder.lockCanvas() ?: return
        try {
            canvas.save()
            // تطبيق اهتزاز الشاشة عند الاصطدام
            if (shakeTime > 0f) {
                val sx = (Random.nextFloat() - 0.5f) * 35f * shakeTime
                val sy = (Random.nextFloat() - 0.5f) * 35f * shakeTime
                canvas.translate(sx, sy)
            }

            // خلفية المدينة الليلية المتدرجة
            paint.shader = LinearGradient(0f, 0f, 0f, screenHeight.toFloat(),
                Color.parseColor("#0A0118"), Color.parseColor("#1D053B"), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, screenWidth.toFloat(), screenHeight.toFloat(), paint)
            paint.shader = null

            // الشارع
            paint.color = Color.parseColor("#140B29")
            canvas.drawRect(roadLeft, 0f, roadRight, screenHeight.toFloat(), paint)

            // حواف الشارع المخططة (Curbs)
            val curbW = 16f
            var cy = roadOffset - 160f
            var toggle = true
            while (cy < screenHeight) {
                paint.color = if (toggle) neonPink else Color.parseColor("#2A1B4E")
                canvas.drawRect(roadLeft - curbW, cy, roadLeft, cy + 80f, paint)
                canvas.drawRect(roadRight, cy, roadRight + curbW, cy + 80f, paint)
                cy += 80f
                toggle = !toggle
            }

            // خطوط المسارات المتقطعة
            paint.color = Color.argb(140, 0, 245, 255)
            paint.strokeWidth = 6f
            val lane1 = roadLeft + roadWidth / 3f
            val lane2 = roadLeft + (roadWidth * 2f) / 3f
            var ly = roadOffset - 160f
            while (ly < screenHeight) {
                canvas.drawLine(lane1, ly, lane1, ly + 80f, paint)
                canvas.drawLine(lane2, ly, lane2, ly + 80f, paint)
                ly += 160f
            }

            // خطوط أثر التايرات (Skid Marks)
            for (s in skidMarks) {
                paint.color = Color.argb(s.alpha, 255, 42, 133)
                canvas.drawCircle(s.x, s.y, 7f, paint)
            }

            // كرات الطاقة (Nitro Orbs)
            for (o in orbs) {
                paint.color = Color.argb(90, 0, 245, 255)
                canvas.drawCircle(o.x, o.y, 38f, paint)
                paint.color = neonCyan
                canvas.drawCircle(o.x, o.y, 20f, paint)
                paint.color = Color.WHITE
                canvas.drawCircle(o.x, o.y, 9f, paint)
            }

            // رسم سيارات الخصوم
            for (e in enemies) {
                drawDetailedCar(canvas, e.x, e.y, 0f, e.color, isPlayer = false)
            }

            // رسم سيارة اللاعب
            if (gameState != State.GAME_OVER) {
                drawDetailedCar(canvas, playerX, playerY, playerAngle, neonPink, isPlayer = true)
            }

            // رسم الجزيئات (Particles)
            for (p in particles) {
                paint.color = Color.argb((p.life * 255).toInt().coerceIn(0, 255),
                    Color.red(p.color), Color.green(p.color), Color.blue(p.color))
                canvas.drawCircle(p.x, p.y, p.size * p.life, paint)
            }

            // واجهة المستخدم (HUD)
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

        val hw = carW / 2f
        val hh = carH / 2f

        // ظل تحت السيارة
        paint.color = Color.argb(110, 0, 0, 0)
        canvas.drawRoundRect(-hw + 8f, -hh + 12f, hw + 8f, hh + 12f, 24f, 24f, paint)

        // إضاءة أمامية (Headlight beams) للاعب
        if (isPlayer) {
            paint.shader = LinearGradient(0f, -hh, 0f, -hh - 260f,
                Color.argb(130, 0, 245, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            val beam = Path().apply {
                moveTo(-hw + 14f, -hh)
                lineTo(-hw - 45f, -hh - 260f)
                lineTo(hw + 45f, -hh - 260f)
                lineTo(hw - 14f, -hh)
                close()
            }
            canvas.drawPath(beam, paint)
            paint.shader = null
        }

        // الإطارات (Tires)
        paint.color = Color.parseColor("#0B0B10")
        canvas.drawRoundRect(-hw - 8f, -hh + 26f, -hw + 6f, -hh + 66f, 6f, 6f, paint)
        canvas.drawRoundRect(hw - 6f, -hh + 26f, hw + 8f, -hh + 66f, 6f, 6f, paint)
        canvas.drawRoundRect(-hw - 8f, hh - 66f, -hw + 6f, hh - 26f, 6f, 6f, paint)
        canvas.drawRoundRect(hw - 6f, hh - 66f, hw + 8f, hh - 26f, 6f, 6f, paint)

        // الهيكل الخارجي (Body)
        paint.color = bodyColor
        canvas.drawRoundRect(-hw, -hh, hw, hh, 24f, 24f, paint)

        // خط نيون وسطي رياضي
        paint.color = Color.argb(180, 255, 255, 255)
        canvas.drawRect(-7f, -hh + 6f, 7f, hh - 6f, paint)

        // الزجاج الأمامي والخلفي (Windshields)
        paint.color = Color.parseColor("#11172A")
        canvas.drawRoundRect(-hw + 14f, -hh + 44f, hw - 14f, -hh + 88f, 12f, 12f, paint)
        canvas.drawRoundRect(-hw + 18f, hh - 68f, hw - 18f, hh - 34f, 10f, 10f, paint)

        // سقف السيارة
        paint.color = Color.argb(120, 0, 0, 0)
        canvas.drawRoundRect(-hw + 18f, -hh + 88f, hw - 18f, hh - 68f, 8f, 8f, paint)

        // أضواء أمامية وخلفية
        paint.color = if (isPlayer) Color.WHITE else neonYellow
        canvas.drawRoundRect(-hw + 12f, -hh + 4f, -hw + 32f, -hh + 14f, 4f, 4f, paint)
        canvas.drawRoundRect(hw - 32f, -hh + 4f, hw - 12f, -hh + 14f, 4f, 4f, paint)

        paint.color = Color.parseColor("#FF0033")
        canvas.drawRoundRect(-hw + 10f, hh - 14f, -hw + 34f, hh - 4f, 4f, 4f, paint)
        canvas.drawRoundRect(hw - 34f, hh - 14f, hw - 10f, hh - 4f, 4f, 4f, paint)

        // جناح خلفي (Spoiler) لسيارة اللاعب
        if (isPlayer) {
            paint.color = neonCyan
            canvas.drawRoundRect(-hw - 6f, hh - 26f, hw + 6f, hh - 12f, 6f, 6f, paint)
        }

        canvas.restore()
    }

    private fun drawUI(canvas: Canvas) {
        if (gameState == State.PLAYING) {
            // النتيجة وأعلى نتيجة
            paint.color = Color.WHITE
            paint.textSize = 54f
            paint.isFakeBoldText = true
            paint.textAlign = Paint.Align.LEFT
            canvas.drawText("SCORE: $score", 40f, 90f, paint)

            paint.color = neonYellow
            paint.textSize = 34f
            canvas.drawText("BEST: $highScore", 40f, 138f, paint)

            // شريط النايترو (Nitro Bar)
            val barW = 280f
            val barH = 26f
            val barX = screenWidth - barW - 40f
            val barY = 64f
            paint.color = Color.argb(120, 255, 255, 255)
            canvas.drawRoundRect(barX, barY, barX + barW, barY + barH, 13f, 13f, paint)

            paint.color = if (isNitroActive) neonPink else neonCyan
            val fillW = barW * (nitro / 100f)
            canvas.drawRoundRect(barX, barY, barX + fillW, barY + barH, 13f, 13f, paint)

            paint.color = Color.WHITE
            paint.textSize = 26f
            paint.textAlign = Paint.Align.RIGHT
            canvas.drawText(if (isNitroActive) "NITRO ON!" else "NITRO", screenWidth - 40f, barY + barH + 34f, paint)

            // زر نايترو شفاف بالزاوية
            val btnR = 75f
            val btnX = screenWidth - 115f
            val btnY = screenHeight - 135f
            paint.color = if (isNitroActive) Color.argb(170, 255, 42, 133) else Color.argb(90, 0, 245, 255)
            canvas.drawCircle(btnX, btnY, btnR, paint)
            paint.color = Color.WHITE
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = 30f
            canvas.drawText("NOS", btnX, btnY + 12f, paint)
        } else if (gameState == State.MENU) {
            paint.color = Color.argb(160, 10, 1, 24)
            canvas.drawRect(0f, 0f, screenWidth.toFloat(), screenHeight.toFloat(), paint)

            paint.textAlign = Paint.Align.CENTER
            paint.color = neonCyan
            paint.textSize = 110f
            paint.isFakeBoldText = true
            canvas.drawText("NEON DRIFT", screenWidth / 2f, screenHeight * 0.35f, paint)

            paint.color = neonPink
            paint.textSize = 42f
            canvas.drawText("V2.0 TURBO EDITION", screenWidth / 2f, screenHeight * 0.42f, paint)

            // زر البدء
            val bw = 420f
            val bh = 120f
            val bx = screenWidth / 2f - bw / 2f
            val by = screenHeight * 0.56f
            paint.color = neonPink
            canvas.drawRoundRect(bx, by, bx + bw, by + bh, 60f, 60f, paint)
            paint.color = Color.WHITE
            paint.textSize = 52f
            canvas.drawText("TAP TO RACE", screenWidth / 2f, by + 78f, paint)

            paint.color = neonYellow
            paint.textSize = 36f
            canvas.drawText("BEST SCORE: $highScore", screenWidth / 2f, by + 200f, paint)
        } else if (gameState == State.GAME_OVER) {
            paint.color = Color.argb(175, 10, 1, 24)
            canvas.drawRect(0f, 0f, screenWidth.toFloat(), screenHeight.toFloat(), paint)

            paint.textAlign = Paint.Align.CENTER
            paint.color = neonPink
            paint.textSize = 100f
            paint.isFakeBoldText = true
            canvas.drawText("CRASHED!", screenWidth / 2f, screenHeight * 0.36f, paint)

            paint.color = Color.WHITE
            paint.textSize = 54f
            canvas.drawText("SCORE: $score", screenWidth / 2f, screenHeight * 0.46f, paint)

            paint.color = neonYellow
            paint.textSize = 42f
            canvas.drawText("BEST: $highScore", screenWidth / 2f, screenHeight * 0.52f, paint)

            val bw = 420f
            val bh = 120f
            val bx = screenWidth / 2f - bw / 2f
            val by = screenHeight * 0.60f
            paint.color = neonCyan
            canvas.drawRoundRect(bx, by, bx + bw, by + bh, 60f, 60f, paint)
            paint.color = Color.parseColor("#0A0118")
            paint.textSize = 50f
            canvas.drawText("RETRY", screenWidth / 2f, by + 78f, paint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (gameState == State.MENU || gameState == State.GAME_OVER) {
            if (action == MotionEvent.ACTION_DOWN) {
                resetPositions()
                gameState = State.PLAYING
            }
            return true
        }

        // زر النايترو بالزاوية اليمنى السفلى
        var hitNitro = false
        for (i in 0 until event.pointerCount) {
            val px = event.getX(i)
            val py = event.getY(i)
            if (px > screenWidth - 220f && py > screenHeight - 240f) {
                if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_POINTER_UP) {
                    hitNitro = true
                }
            } else if (action != MotionEvent.ACTION_UP) {
                targetX = px
            }
        }
        isNitroActive = hitNitro && nitro > 0f
        return true
    }
}
