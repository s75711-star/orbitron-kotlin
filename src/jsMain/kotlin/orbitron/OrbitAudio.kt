package orbitron

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

data class ScaleDef(val key: String, val label: String, val root: Int, val intervals: IntArray)

object Scales {
    val PENTATONIC = ScaleDef("pentatonic", "Pentatonic", 48, intArrayOf(0, 2, 4, 7, 9))
    val LYDIAN = ScaleDef("lydian", "Lydian", 48, intArrayOf(0, 2, 4, 6, 7, 9, 11))
    val DORIAN = ScaleDef("dorian", "Dorian", 50, intArrayOf(0, 2, 3, 5, 7, 9, 10))
    val HIRAJOSHI = ScaleDef("hirajoshi", "Hirajoshi", 48, intArrayOf(0, 2, 3, 7, 8))
    val MAJ7 = ScaleDef("maj7", "Major 7", 48, intArrayOf(0, 4, 7, 11, 14, 16))

    private val byKey = mapOf(
        PENTATONIC.key to PENTATONIC,
        LYDIAN.key to LYDIAN,
        DORIAN.key to DORIAN,
        HIRAJOSHI.key to HIRAJOSHI,
        MAJ7.key to MAJ7
    )

    fun find(key: String): ScaleDef = byKey[key] ?: PENTATONIC
}

private fun midiToFreq(midi: Int): Double = 440.0 * 2.0.pow((midi - 69).toDouble() / 12.0)

/**
 * Procedural Web Audio API synthesizer implemented in Kotlin/JS.
 * Uses zero external samples so it runs cleanly on Chrome desktop & mobile.
 */
class OrbitAudio {
    private var ctx: dynamic = null
    private var master: dynamic = null
    private var dryGain: dynamic = null
    private var wetGain: dynamic = null

    var enabled: Boolean = false
        private set
    var scaleKey: String = Scales.PENTATONIC.key
        private set
    var timbre: String = "glass"
        private set
    var volume: Double = 0.7
        private set
    var reverbMix: Double = 0.55
        private set

    private var activeVoices: Int = 0
    private val maxVoices: Int = 24
    private var lastTriggerTime: Double = 0.0

    private fun createImpulseResponse(audioCtx: dynamic, duration: Double = 2.7, decay: Double = 2.9): dynamic {
        val sampleRate = (audioCtx.sampleRate as Number).toDouble()
        val length = (sampleRate * duration).toInt()
        val impulse = audioCtx.createBuffer(2, length, sampleRate)

        for (ch in 0..1) {
            val channelData = impulse.getChannelData(ch)
            var lp = 0.0
            for (i in 0 until length) {
                val t = i.toDouble() / length.toDouble()
                val env = (1.0 - t).pow(decay)
                val white = Random.nextDouble() * 2.0 - 1.0
                lp = lp * 0.72 + white * 0.28
                channelData[i] = lp * env * 0.9
            }
        }
        return impulse
    }

    fun init() {
        if (ctx != null) return
        val hasAudioCtx = js("typeof (window.AudioContext || window.webkitAudioContext) === 'function'") as Boolean
        if (!hasAudioCtx) return

        val audioCtx: dynamic = js("new (window.AudioContext || window.webkitAudioContext)()")
        ctx = audioCtx

        val compressor = audioCtx.createDynamicsCompressor()
        compressor.threshold.value = -14.0
        compressor.knee.value = 18.0
        compressor.ratio.value = 6.0
        compressor.attack.value = 0.004
        compressor.release.value = 0.18

        val masterGain = audioCtx.createGain()
        masterGain.gain.value = volume * 0.6

        val dry = audioCtx.createGain()
        val wet = audioCtx.createGain()
        dry.gain.value = 0.85
        wet.gain.value = reverbMix * 0.85

        val convolver = audioCtx.createConvolver()
        convolver.buffer = createImpulseResponse(audioCtx)

        val delayL = audioCtx.createDelay(1.0)
        val delayR = audioCtx.createDelay(1.0)
        delayL.delayTime.value = 0.28
        delayR.delayTime.value = 0.42

        val fbL = audioCtx.createGain()
        val fbR = audioCtx.createGain()
        fbL.gain.value = 0.34
        fbR.gain.value = 0.32

        val delayFilter = audioCtx.createBiquadFilter()
        delayFilter.type = "lowpass"
        delayFilter.frequency.value = 2600.0

        val delayOut = audioCtx.createGain()
        delayOut.gain.value = 0.24

        val hasPanner = audioCtx.createStereoPanner != undefined
        val panL: dynamic = if (hasPanner) audioCtx.createStereoPanner() else null
        val panR: dynamic = if (hasPanner) audioCtx.createStereoPanner() else null
        if (panL != null) panL.pan.value = -0.55
        if (panR != null) panR.pan.value = 0.55

        dry.connect(compressor)
        wet.connect(convolver)
        convolver.connect(compressor)

        wet.connect(delayFilter)
        delayFilter.connect(delayL)
        delayL.connect(fbL)
        fbL.connect(delayR)
        delayR.connect(fbR)
        fbR.connect(delayL)

        if (panL != null && panR != null) {
            delayL.connect(panL)
            panL.connect(delayOut)
            delayR.connect(panR)
            panR.connect(delayOut)
        } else {
            delayL.connect(delayOut)
            delayR.connect(delayOut)
        }
        delayOut.connect(compressor)

        compressor.connect(masterGain)
        masterGain.connect(audioCtx.destination)

        master = masterGain
        dryGain = dry
        wetGain = wet
    }

    fun setEnabled(on: Boolean, onResult: (Boolean) -> Unit = {}) {
        if (on) {
            init()
            val audioCtx = ctx
            if (audioCtx == null) {
                enabled = false
                onResult(false)
                return
            }
            if ((audioCtx.state as String) == "suspended") {
                val promise: dynamic = audioCtx.resume()
                promise.then({
                    enabled = (audioCtx.state as String) == "running"
                    if (enabled) {
                        master.gain.setTargetAtTime(volume * 0.6, audioCtx.currentTime, 0.04)
                    }
                    onResult(enabled)
                }, {
                    enabled = false
                    onResult(false)
                })
                return
            }
            enabled = (audioCtx.state as String) == "running"
            if (enabled) {
                master.gain.setTargetAtTime(volume * 0.6, audioCtx.currentTime, 0.04)
            }
            onResult(enabled)
        } else {
            enabled = false
            val audioCtx = ctx
            if (master != null && audioCtx != null) {
                master.gain.setTargetAtTime(0.0, audioCtx.currentTime, 0.05)
            }
            onResult(false)
        }
    }

    fun setVolume(value: Double) {
        volume = value.coerceIn(0.0, 1.0)
        val audioCtx = ctx
        if (master != null && audioCtx != null && enabled) {
            master.gain.setTargetAtTime(volume * 0.6, audioCtx.currentTime, 0.04)
        }
    }

    fun setReverb(value: Double) {
        reverbMix = value.coerceIn(0.0, 1.0)
        val audioCtx = ctx
        if (wetGain != null && audioCtx != null) {
            wetGain.gain.setTargetAtTime(reverbMix * 0.85, audioCtx.currentTime, 0.05)
        }
    }

    fun setScale(key: String) {
        scaleKey = Scales.find(key).key
    }

    fun setTimbre(value: String) {
        timbre = value
    }

    private fun degreeToFrequency(degreeNorm: Double): Double {
        val def = Scales.find(scaleKey)
        val octaves = 3
        val totalNotes = def.intervals.size * octaves
        val clamped = degreeNorm.coerceIn(0.0, 0.999)
        val idx = floor(clamped * totalNotes).toInt()
        val oct = idx / def.intervals.size
        val note = def.intervals[idx % def.intervals.size]
        return midiToFreq(def.root + oct * 12 + note)
    }

    fun trigger(degreeNorm: Double, velocity: Double = 0.6, pan: Double = 0.0, isSoft: Boolean = false) {
        val audioCtx = ctx ?: return
        if (!enabled || (audioCtx.state as String) != "running") return

        val now = (audioCtx.currentTime as Number).toDouble()
        if (now - lastTriggerTime < 0.018 || activeVoices >= maxVoices) return
        lastTriggerTime = now

        val freq = degreeToFrequency(degreeNorm)
        val gainPeak = (velocity * if (isSoft) 0.16 else 0.28).coerceIn(0.04, 0.45)

        val voiceGain = audioCtx.createGain()
        val hasPanner = audioCtx.createStereoPanner != undefined
        val panner: dynamic = if (hasPanner) audioCtx.createStereoPanner() else null
        if (panner != null) {
            panner.pan.value = pan.coerceIn(-0.85, 0.85)
            voiceGain.connect(panner)
            panner.connect(dryGain)
            panner.connect(wetGain)
        } else {
            voiceGain.connect(dryGain)
            voiceGain.connect(wetGain)
        }

        val osc1 = audioCtx.createOscillator()
        var osc2: dynamic = null
        var modGain: dynamic = null
        var filter: dynamic = null
        val duration: Double

        when (timbre) {
            "glass" -> {
                osc1.type = "sine"
                osc1.frequency.setValueAtTime(freq, now)
                osc2 = audioCtx.createOscillator()
                osc2.type = "triangle"
                osc2.frequency.setValueAtTime(freq * 2.002, now)
                modGain = audioCtx.createGain()
                modGain.gain.setValueAtTime(0.14, now)
                modGain.gain.exponentialRampToValueAtTime(0.001, now + 0.9)
                osc1.connect(voiceGain)
                osc2.connect(modGain)
                modGain.connect(voiceGain)

                duration = if (isSoft) 0.95 else 1.9
                voiceGain.gain.setValueAtTime(0.0001, now)
                voiceGain.gain.linearRampToValueAtTime(gainPeak, now + 0.008)
                voiceGain.gain.exponentialRampToValueAtTime(0.0001, now + duration)
            }
            "marimba" -> {
                osc1.type = "sine"
                osc1.frequency.setValueAtTime(freq, now)
                osc2 = audioCtx.createOscillator()
                osc2.type = "sine"
                osc2.frequency.setValueAtTime(freq * 4.0, now)
                modGain = audioCtx.createGain()
                modGain.gain.setValueAtTime(0.18, now)
                modGain.gain.exponentialRampToValueAtTime(0.001, now + 0.075)
                osc1.connect(voiceGain)
                osc2.connect(modGain)
                modGain.connect(voiceGain)

                duration = if (isSoft) 0.45 else 0.72
                voiceGain.gain.setValueAtTime(0.0001, now)
                voiceGain.gain.linearRampToValueAtTime(gainPeak * 1.15, now + 0.004)
                voiceGain.gain.exponentialRampToValueAtTime(0.0001, now + duration)
            }
            "pad" -> {
                osc1.type = "triangle"
                osc1.frequency.setValueAtTime(freq * 0.998, now)
                osc2 = audioCtx.createOscillator()
                osc2.type = "sine"
                osc2.frequency.setValueAtTime(freq * 1.003, now)
                filter = audioCtx.createBiquadFilter()
                filter.type = "lowpass"
                filter.frequency.setValueAtTime(min(2400.0, freq * 3.5), now)
                osc1.connect(filter)
                osc2.connect(filter)
                filter.connect(voiceGain)

                duration = if (isSoft) 1.5 else 2.8
                voiceGain.gain.setValueAtTime(0.0001, now)
                voiceGain.gain.linearRampToValueAtTime(gainPeak * 0.65, now + 0.16)
                voiceGain.gain.exponentialRampToValueAtTime(0.0001, now + duration)
            }
            else -> {
                osc1.type = "sawtooth"
                osc1.frequency.setValueAtTime(freq, now)
                filter = audioCtx.createBiquadFilter()
                filter.type = "lowpass"
                filter.Q.value = 3.2
                filter.frequency.setValueAtTime(min(5200.0, freq * 7.0), now)
                filter.frequency.exponentialRampToValueAtTime(max(220.0, freq * 1.4), now + 0.35)
                osc1.connect(filter)
                filter.connect(voiceGain)

                duration = if (isSoft) 0.5 else 1.05
                voiceGain.gain.setValueAtTime(0.0001, now)
                voiceGain.gain.linearRampToValueAtTime(gainPeak * 0.72, now + 0.006)
                voiceGain.gain.exponentialRampToValueAtTime(0.0001, now + duration)
            }
        }

        activeVoices += 1
        osc1.start(now)
        osc1.stop(now + duration + 0.05)
        if (osc2 != null) {
            osc2.start(now)
            osc2.stop(now + duration + 0.05)
        }

        osc1.onended = {
            activeVoices = max(0, activeVoices - 1)
            osc1.disconnect()
            if (osc2 != null) osc2.disconnect()
            if (modGain != null) modGain.disconnect()
            if (filter != null) filter.disconnect()
            voiceGain.disconnect()
            if (panner != null) panner.disconnect()
        }
    }
}
