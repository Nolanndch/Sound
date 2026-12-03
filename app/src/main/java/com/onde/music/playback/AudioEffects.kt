package com.onde.music.playback

import android.content.SharedPreferences
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow

data class EqBand(val centerHz: Int, val level: Int)

data class EqState(
    val available: Boolean = false,
    val enabled: Boolean = false,
    val bands: List<EqBand> = emptyList(),
    val min: Int = -1500,
    val max: Int = 1500,
    val presets: List<String> = emptyList(),
    val preset: Int = -1,
    val bass: Int = 0,
    val bassSupported: Boolean = false,
    val virt: Int = 0,
    val virtSupported: Boolean = false,
)

private val PRESET_FR = mapOf(
    "Normal" to "Normal", "Classical" to "Classique", "Dance" to "Dance", "Flat" to "Plat", "Folk" to "Folk",
    "Heavy Metal" to "Metal", "Hip Hop" to "Hip-hop", "Jazz" to "Jazz", "Pop" to "Pop", "Rock" to "Rock",
)

class AudioEffects(private val prefs: SharedPreferences) {
    val state = MutableStateFlow(EqState(enabled = prefs.getBoolean("eq_on", false)))
    private var eq: Equalizer? = null
    private var bass: BassBoost? = null
    private var virt: Virtualizer? = null
    private var dyn: DynamicsProcessing? = null
    private var trackGain: Float? = null

    fun attach(sessionId: Int) {
        release()
        if (sessionId <= 0) return
        val on = prefs.getBoolean("eq_on", false)
        eq = runCatching {
            Equalizer(0, sessionId).also { e ->
                val n = e.numberOfBands.toInt()
                val preset = prefs.getInt("eq_preset", -1)
                val saved = prefs.getString("eq_levels", null)?.split(',')?.mapNotNull { it.toIntOrNull() }
                if (preset in 0 until e.numberOfPresets) e.usePreset(preset.toShort())
                else if (saved != null && saved.size == n) saved.forEachIndexed { i, l -> e.setBandLevel(i.toShort(), l.toShort()) }
                e.enabled = on
            }
        }.getOrNull()
        bass = runCatching {
            BassBoost(0, sessionId).also { b ->
                if (b.strengthSupported) b.setStrength(prefs.getInt("bass", 0).toShort())
                b.enabled = on
            }
        }.getOrNull()
        virt = runCatching {
            Virtualizer(0, sessionId).also { v ->
                if (v.strengthSupported) v.setStrength(prefs.getInt("virt", 0).toShort())
                v.enabled = on
            }
        }.getOrNull()
        dyn = runCatching {
            val cfg = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
                false, 0, true, 1, false, 0, true,
            ).build()
            DynamicsProcessing(0, sessionId, cfg)
        }.getOrNull()
        applyNormalization()
        publish()
    }

    /** Gain ReplayGain du titre en cours (null = pas de tag : compression douce à la place). */
    fun setTrackGain(db: Float?) {
        trackGain = db
        applyNormalization()
    }

    fun setNormalize(on: Boolean) {
        prefs.edit { putBoolean("normalize", on) }
        applyNormalization()
    }

    private fun applyNormalization() {
        val d = dyn ?: return
        runCatching {
            if (!prefs.getBoolean("normalize", true)) { d.enabled = false; return }
            val g = trackGain
            // Bande unique sur tout le spectre : compresseur doux (3:1 sous -24 dB, +6 dB de compensation)
            // utilisé seulement quand le fichier n'a pas de tag ReplayGain.
            d.setMbcBandAllChannelsTo(0, DynamicsProcessing.MbcBand(g == null, 20_000f, 10f, 250f, 3f, -24f, 6f, -90f, 1f, 0f, 6f))
            // Jamais de gain positif : un boost ReplayGain faisait dépasser 0 dBFS et le limiteur (attaque 1 ms)
            // laissait passer les pics saturés → grésillement sur les titres forts.
            d.setInputGainAllChannelsTo((g ?: 0f).coerceIn(-15f, 0f))
            // Limiteur de sécurité.
            d.setLimiterAllChannelsTo(DynamicsProcessing.Limiter(true, true, 0, 1f, 60f, 10f, -1f, 0f))
            d.enabled = true
        }
    }

    private fun publish() {
        val on = prefs.getBoolean("eq_on", false)
        val e = eq
        state.value = runCatching {
            if (e == null) EqState(enabled = on) else {
                val range = e.bandLevelRange
                EqState(
                    available = true,
                    enabled = on,
                    bands = (0 until e.numberOfBands).map { i ->
                        EqBand(e.getCenterFreq(i.toShort()) / 1000, e.getBandLevel(i.toShort()).toInt())
                    },
                    min = range[0].toInt(),
                    max = range[1].toInt(),
                    presets = (0 until e.numberOfPresets).map { i ->
                        val n = e.getPresetName(i.toShort()); PRESET_FR[n] ?: n
                    },
                    preset = prefs.getInt("eq_preset", -1),
                    bass = prefs.getInt("bass", 0),
                    bassSupported = bass?.strengthSupported == true,
                    virt = prefs.getInt("virt", 0),
                    virtSupported = virt?.strengthSupported == true,
                )
            }
        }.getOrDefault(EqState(enabled = on))
    }

    private fun saveLevels() {
        val e = eq ?: return
        runCatching {
            val l = (0 until e.numberOfBands).joinToString(",") { e.getBandLevel(it.toShort()).toString() }
            prefs.edit { putString("eq_levels", l) }
        }
    }

    fun setEnabled(on: Boolean) {
        prefs.edit { putBoolean("eq_on", on) }
        runCatching { eq?.enabled = on }
        runCatching { bass?.enabled = on }
        runCatching { virt?.enabled = on }
        publish()
    }

    fun setBand(index: Int, level: Int) {
        runCatching { eq?.setBandLevel(index.toShort(), level.toShort()) }
        prefs.edit { putInt("eq_preset", -1) }
        saveLevels()
        publish()
    }

    fun usePreset(index: Int) {
        runCatching { eq?.usePreset(index.toShort()) }
        prefs.edit { putInt("eq_preset", index) }
        saveLevels()
        publish()
    }

    fun reset() {
        val e = eq ?: return
        runCatching { for (i in 0 until e.numberOfBands) e.setBandLevel(i.toShort(), 0) }
        prefs.edit { putInt("eq_preset", -1) }
        saveLevels()
        setBass(0)
        setVirt(0)
    }

    fun setBass(v: Int) {
        prefs.edit { putInt("bass", v) }
        runCatching { bass?.setStrength(v.toShort()) }
        publish()
    }

    fun setVirt(v: Int) {
        prefs.edit { putInt("virt", v) }
        runCatching { virt?.setStrength(v.toShort()) }
        publish()
    }

    fun release() {
        runCatching { eq?.release() }
        runCatching { bass?.release() }
        runCatching { virt?.release() }
        runCatching { dyn?.release() }
        eq = null; bass = null; virt = null; dyn = null
    }
}
