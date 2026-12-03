package com.onde.music

import android.app.Application
import com.onde.music.data.OndeDb
import com.onde.music.data.Repository
import com.onde.music.data.LyricsRepository
import com.onde.music.data.Settings
import com.onde.music.playback.AudioEffects
import com.onde.music.playback.PlayerConnection
import com.onde.music.ui.AppController

class OndeApp : Application() {
    lateinit var settings: Settings
        private set
    lateinit var db: OndeDb
        private set
    lateinit var repo: Repository
        private set
    lateinit var effects: AudioEffects
        private set

    val player: PlayerConnection by lazy { PlayerConnection(this) }
    val ui: AppController by lazy { AppController(this) }
    val lyrics: LyricsRepository by lazy { LyricsRepository(this, settings) }

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
        db = OndeDb(this)
        repo = Repository(this, db, settings)
        effects = AudioEffects(settings.prefs)
    }
}
