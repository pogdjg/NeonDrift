package com.example.neondrift

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.random.Random

class GameView(context: Context) : SurfaceView(context), SurfaceHolder.Callback, Runnable {
    private var thread: Thread? = null
    private var isPlaying = false
    private var screenWidth = 0
    private var screenHeight = 0

    private val bgPaint = Paint().apply { color = Color.parseColor("#0D0221") }
    private val roadPaint = Paint().apply { color = Color.parseColor("#190B33") }
    private val lanePaint = Paint().apply {
        color = Color.parseColor("#00F0FF")
        strokeWidth = 6f
        setShadowLayer(12f, 0f, 0f, Color.parseColor("#00F0FF"))
    }
    private val playerPaint = Paint().apply {
        color = Color.parseColor("#FF2A85")
        setShadowLayer(20f, 0f, 0f, Color.parseColor("#FF2A85"))
    }
    private val enemyPaint = Paint().apply {
        color = Color.parseColor("#FFE600")
        setShadowLayer(15f, 0f, 0f, Color.parseColor("#FFE600"))
    }
    private val textPaint = Paint().apply {
        color = Color.WHITE
        textSize = 60f
        isFakeBoldText = true
        setShadowLayer(10f, 0f, 0f, Color.parseColor("#00F0FF"))
    }

    private var playerX = 0f
    private var playerY = 0f
    private val carWidth = 100f
    private val carHeight = 180f
    private var targetX = 0f
    private var roadOffset = 0f
    private var score = 0
    private var speed = 18f
    private var isGameOver = false

    private data class EnemyCar(var x: Float, var y: Float, val w: Float, val h: Float)
    private val enemies = mutableListOf<EnemyCar>()
    private var spawnTimer = 0

    init {
        holder.addCallback(this)
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        screenWidth = width
        screenHeight = height
        resetGame()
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

    private fun resetGame() {
        playerX = screenWidth / 2f - carWidth / 2f
        targetX = playerX
        playerY = screenHeight - carHeight - 150f
        enemies.clear()
        score = 0
        speed = 18f
        isGameOver = false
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
        if (isGameOver) return

        playerX += (targetX - playerX) * 0.2f
        if (playerX < 60f) playerX = 60f
        if (playerX > screenWidth - carWidth - 60f) playerX = screenWidth - carWidth - 60f

        roadOffset += speed
        if (roadOffset > 120f) roadOffset = 0f

        spawnTimer++
        if (spawnTimer > 45) {
            spawnTimer = 0
            val ex = Random.nextFloat() * (screenWidth - carWidth - 140f) + 70f
            enemies.add(EnemyCar(ex, -carHeight, carWidth, carHeight))
        }

        val iterator = enemies.iterator()
        while (iterator.hasNext()) {
            val e = iterator.next()
            e.y += speed * 0.85f

            if (playerX < e.x + e.w - 15 && playerX + carWidth - 15 > e.x &&
                playerY < e.y + e.h - 15 && playerY + carHeight - 15 > e.y) {
                isGameOver = true
            }

            if (e.y > screenHeight) {
                iterator.remove()
                score += 10
                if (score % 100 == 0) speed += 2f
            }
        }
    }

    private fun draw() {
        val canvas: Canvas = holder.lockCanvas() ?: return
        try {
            canvas.drawRect(0f, 0f, screenWidth.toFloat(), screenHeight.toFloat(), bgPaint)
            canvas.drawRect(50f, 0f, screenWidth - 50f, screenHeight.toFloat(), roadPaint)

            canvas.drawLine(50f, 0f, 50f, screenHeight.toFloat(), lanePaint)
            canvas.drawLine(screenWidth - 50f, 0f, screenWidth - 50f, screenHeight.toFloat(), lanePaint)
            val centerX = screenWidth / 2f
            var y = roadOffset - 120f
            while (y < screenHeight) {
                canvas.drawLine(centerX, y, centerX, y + 60f, lanePaint)
                y += 120f
            }

            val playerRect = RectF(playerX, playerY, playerX + carWidth, playerY + carHeight)
            canvas.drawRoundRect(playerRect, 20f, 20f, playerPaint)

            for (e in enemies) {
                val rect = RectF(e.x, e.y, e.x + e.w, e.y + e.h)
                canvas.drawRoundRect(rect, 20f, 20f, enemyPaint)
            }

            canvas.drawText("SCORE: $score", 80f, 120f, textPaint)

            if (isGameOver) {
                textPaint.textAlign = Paint.Align.CENTER
                canvas.drawText("GAME OVER", screenWidth / 2f, screenHeight / 2f - 40f, textPaint)
                textPaint.textSize = 40f
                canvas.drawText("Tap to Restart", screenWidth / 2f, screenHeight / 2f + 40f, textPaint)
                textPaint.textSize = 60f
                textPaint.textAlign = Paint.Align.LEFT
            }
        } finally {
            holder.unlockCanvasAndPost(canvas)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isGameOver && event.action == MotionEvent.ACTION_DOWN) {
            resetGame()
            return true
        }
        when (event.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                targetX = event.x - carWidth / 2f
            }
        }
        return true
    }
}
