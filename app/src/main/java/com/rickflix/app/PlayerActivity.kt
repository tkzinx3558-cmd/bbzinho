package com.rickflix.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlin.concurrent.thread

class PlayerActivity : AppCompatActivity() {

    companion object {
        fun start(ctx: Context, itemId: String, url: String, label: String) {
            if (url.isBlank()) { Toast.makeText(ctx, "Este título não tem link de vídeo.", Toast.LENGTH_SHORT).show(); return }
            ctx.startActivity(Intent(ctx, PlayerActivity::class.java)
                .putExtra("itemId", itemId).putExtra("url", url).putExtra("label", label))
        }
    }

    private var player: ExoPlayer? = null
    private lateinit var repo: Repo
    private lateinit var url: String
    private lateinit var itemId: String
    private lateinit var label: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_player)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        repo = Repo(this)
        url = intent.getStringExtra("url") ?: ""
        itemId = intent.getStringExtra("itemId") ?: ""
        label = intent.getStringExtra("label") ?: ""
    }

    override fun onStart() {
        super.onStart()
        val view = findViewById<PlayerView>(R.id.playerView)
        val p = ExoPlayer.Builder(this).build()
        player = p
        view.player = p
        view.keepScreenOn = true
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Toast.makeText(this@PlayerActivity, "Não foi possível reproduzir: ${error.errorCodeName}", Toast.LENGTH_LONG).show()
            }
        })
        view.requestFocus()
        val resume = repo.positionFor(url)
        thread {
            val direct = try { repo.resolve(url) } catch (e: Exception) { null }
            runOnUiThread {
                val pl = player ?: return@runOnUiThread
                if (direct == null) {
                    Toast.makeText(this, "Não foi possível carregar o vídeo.", Toast.LENGTH_LONG).show(); return@runOnUiThread
                }
                pl.setMediaItem(MediaItem.fromUri(direct))
                if (resume > 0) pl.seekTo(resume)
                pl.prepare()
                pl.playWhenReady = true
            }
        }
    }

    override fun onStop() {
        super.onStop()
        player?.let { p ->
            val dur = if (p.duration == C.TIME_UNSET) 0 else p.duration
            repo.saveProgress(HistoryEntry(itemId, url, label, p.currentPosition, dur, System.currentTimeMillis()))
            p.release()
        }
        player = null
    }
}
