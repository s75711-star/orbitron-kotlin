package orbitron

import kotlinx.browser.document
import kotlinx.browser.window
import org.w3c.dom.CanvasLineCap
import org.w3c.dom.CanvasLineJoin
import org.w3c.dom.ROUND
import org.w3c.dom.CanvasRenderingContext2D
import org.w3c.dom.Element
import org.w3c.dom.HTMLButtonElement
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.HTMLDialogElement
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.HTMLOutputElement
import org.w3c.dom.HTMLSelectElement
import org.w3c.dom.events.Event
import org.w3c.dom.events.KeyboardEvent
import org.w3c.dom.pointerevents.PointerEvent
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private val PALETTE = listOf(
    "#6cd4c5", // seafoam
    "#f5a65b", // warm amber
    "#7eb6ff", // glacier blue
    "#ef767a", // coral
    "#e9d8a6", // pale gold
    "#b6a7f5"  // soft iris
)

private const val MAX_PLANETS = 36
private const val MAX_STARS = 8
private const val MAX_GATES = 18
private const val MAX_TRAIL = 58
private const val MAX_RIPPLES = 48
private const val G_BASE = 260000.0
private const val SOFTENING = 38.0

private fun <T : Element> el(id: String): T =
    document.getElementById(id).unsafeCast<T>()

private fun formatFactor(v: Double): String {
    val rounded = (v * 100.0).roundToInt() / 100.0
    val text = rounded.toString()
    return if (text.endsWith(".00")) "${text.dropLast(1)}x" else "${text}x"
}

class OrbitronApp {
    private val canvas: HTMLCanvasElement = el("orbit-canvas")
    private val ctx: CanvasRenderingContext2D = canvas.getContext("2d").unsafeCast<CanvasRenderingContext2D>()
    private val audio = OrbitAudio()

    private val statBodies: HTMLElement = el("stat-bodies")
    private val statGates: HTMLElement = el("stat-gates")
    private val statNotes: HTMLElement = el("stat-notes")
    private val btnAudio: HTMLButtonElement = el("btn-audio")
    private val btnAudioLabel: HTMLElement = el("btn-audio-label")
    private val soundPrompt: HTMLElement = el("sound-prompt")
    private val btnStartAudio: HTMLButtonElement = el("btn-start-audio")
    private val btnTogglePanel: HTMLButtonElement = el("btn-toggle-panel")
    private val panel: HTMLElement = el("synth-panel")
    private val btnHelp: HTMLButtonElement = el("btn-help")
    private val helpDialog: HTMLDialogElement = el("help-dialog")
    private val btnCloseHelp: HTMLButtonElement = el("btn-close-help")
    private val toolHint: HTMLElement = el("tool-hint")
    private val toast: HTMLElement = el("toast")

    private val selectScale: HTMLSelectElement = el("select-scale")
    private val selectTimbre: HTMLSelectElement = el("select-timbre")
    private val rangeReverb: HTMLInputElement = el("range-reverb")
    private val outReverb: HTMLOutputElement = el("out-reverb")
    private val rangeVolume: HTMLInputElement = el("range-volume")
    private val outVolume: HTMLOutputElement = el("out-volume")
    private val rangeGravity: HTMLInputElement = el("range-gravity")
    private val outGravity: HTMLOutputElement = el("out-gravity")
    private val rangeSpeed: HTMLInputElement = el("range-speed")
    private val outSpeed: HTMLOutputElement = el("out-speed")
    private val checkTrails: HTMLInputElement = el("check-trails")
    private val checkBounce: HTMLInputElement = el("check-bounce")

    private val btnRandom: HTMLButtonElement = el("btn-random")
    private val btnShare: HTMLButtonElement = el("btn-share")
    private val btnPlay: HTMLButtonElement = el("btn-play")
    private val btnPlayLabel: HTMLElement = el("btn-play-label")
    private val btnUndo: HTMLButtonElement = el("btn-undo")
    private val btnClear: HTMLButtonElement = el("btn-clear")

    private val toolButtons: List<HTMLButtonElement> = buildList {
        val nodes = document.querySelectorAll(".tool-btn[data-tool]")
        for (i in 0 until nodes.length) add(nodes.item(i).unsafeCast<HTMLButtonElement>())
    }
    private val presetButtons: List<HTMLButtonElement> = buildList {
        val nodes = document.querySelectorAll(".chip[data-preset]")
        for (i in 0 until nodes.length) add(nodes.item(i).unsafeCast<HTMLButtonElement>())
    }

    private var width: Double = window.innerWidth.toDouble()
    private var height: Double = window.innerHeight.toDouble()
    private var lastStarW: Double = 0.0
    private var lastStarH: Double = 0.0
    private var paused: Boolean = false
    private var tool: Tool = Tool.PLANET
    private var preset: String = "binary"
    private var gravity: Double = 1.0
    private var speed: Double = 1.0
    private var trails: Boolean = true
    private var bounce: Boolean = true
    private var noteCount: Int = 0
    private var nextColorIdx: Int = 0

    private val stars = mutableListOf<Star>()
    private val planets = mutableListOf<Planet>()
    private val gates = mutableListOf<Gate>()
    private val ripples = mutableListOf<Ripple>()
    private val bgStars = mutableListOf<BgStar>()
    private val history = mutableListOf<HistoryEntry>()
    private val pointer = PointerState()

    private var clearConfirmUntil: Double = 0.0
    private var toastTimer: Int? = null
    private var rafId: Int? = null
    private var lastFrameTime: Double = 0.0
    private val reducedMotion: Boolean =
        window.matchMedia("(prefers-reduced-motion: reduce)").matches

    fun start() {
        resizeCanvas()
        if (width <= 900.0) {
            panel.classList.add("is-collapsed")
            btnTogglePanel.setAttribute("aria-expanded", "false")
        }

        bindEvents()
        if (!tryLoadFromHash()) {
            loadPreset("binary")
        }
        setTool(Tool.PLANET)

        lastFrameTime = window.performance.now()
        rafId = window.requestAnimationFrame(::loop)

        window.addEventListener("beforeunload", {
            rafId?.let { window.cancelAnimationFrame(it) }
        })
    }

    private fun showToast(message: String) {
        toast.textContent = message
        toast.classList.add("is-visible")
        toastTimer?.let { window.clearTimeout(it) }
        toastTimer = window.setTimeout({ toast.classList.remove("is-visible") }, 1900)
    }

    private fun nextColor(): String {
        val c = PALETTE[nextColorIdx % PALETTE.size]
        nextColorIdx += 1
        return c
    }

    private fun seedBackgroundStars() {
        val count = min(180, ((width * height) / 9000.0).toInt())
        bgStars.clear()
        repeat(count) {
            bgStars.add(
                BgStar(
                    x = Random.nextDouble() * width,
                    y = Random.nextDouble() * height,
                    r = Random.nextDouble() * 1.35 + 0.35,
                    a = Random.nextDouble() * 0.45 + 0.12,
                    twinkle = Random.nextDouble() * PI * 2.0,
                    rate = Random.nextDouble() * 0.8 + 0.3
                )
            )
        }
    }

    private fun resizeCanvas() {
        val rect = canvas.getBoundingClientRect()
        width = max(1.0, if (rect.width > 0.0) rect.width else window.innerWidth.toDouble())
        height = max(1.0, if (rect.height > 0.0) rect.height else window.innerHeight.toDouble())
        val dpr = min(window.devicePixelRatio, 2.0)

        canvas.width = (width * dpr).toInt()
        canvas.height = (height * dpr).toInt()
        ctx.setTransform(dpr, 0.0, 0.0, dpr, 0.0, 0.0)

        if (bgStars.isEmpty() || abs(width - lastStarW) > 160.0 || abs(height - lastStarH) > 160.0) {
            seedBackgroundStars()
            lastStarW = width
            lastStarH = height
        }
    }

    private fun updateStats() {
        statBodies.textContent = planets.size.toString()
        statGates.textContent = gates.size.toString()
        statNotes.textContent = noteCount.toString()
    }

    private fun computeCircularVelocity(x: Double, y: Double): Vec2 {
        if (stars.isEmpty()) {
            val angle = Random.nextDouble() * PI * 2.0
            return Vec2(cos(angle) * 140.0, sin(angle) * 140.0)
        }
        var best = stars[0]
        var bestPull = -1.0
        for (s in stars) {
            val dx = s.x - x
            val dy = s.y - y
            val d2 = dx * dx + dy * dy + SOFTENING * SOFTENING
            val pull = s.mass / d2
            if (pull > bestPull) {
                bestPull = pull
                best = s
            }
        }
        val dx = x - best.x
        val dy = y - best.y
        val dist = max(24.0, hypot(dx, dy))
        val mu = G_BASE * gravity * best.mass
        val vel = sqrt(mu / dist) * 0.96
        return Vec2((-dy / dist) * vel, (dx / dist) * vel)
    }

    private fun addPlanet(
        x: Double,
        y: Double,
        vx: Double,
        vy: Double,
        radius: Double? = null,
        color: String? = null,
        trackUndo: Boolean = true
    ): Planet {
        if (planets.size >= MAX_PLANETS) planets.removeAt(0)
        val planet = Planet(
            x = x,
            y = y,
            vx = vx,
            vy = vy,
            r = radius ?: (5.2 + Random.nextDouble() * 4.4),
            color = color ?: nextColor()
        )
        planets.add(planet)
        if (trackUndo) history.add(HistoryEntry.AddedPlanet(planet))
        updateStats()
        return planet
    }

    private fun addStar(x: Double, y: Double, mass: Double = 1.0, trackUndo: Boolean = true): Star {
        if (stars.size >= MAX_STARS) stars.removeAt(0)
        val star = Star(x, y, mass)
        stars.add(star)
        if (trackUndo) history.add(HistoryEntry.AddedStar(star))
        updateStats()
        return star
    }

    private fun addGate(x1: Double, y1: Double, x2: Double, y2: Double, trackUndo: Boolean = true): Gate? {
        val len = hypot(x2 - x1, y2 - y1)
        if (len < 22.0) return null
        if (gates.size >= MAX_GATES) gates.removeAt(0)
        val gate = Gate(x1, y1, x2, y2, len, PALETTE[gates.size % PALETTE.size])
        gates.add(gate)
        if (trackUndo) history.add(HistoryEntry.AddedGate(gate))
        updateStats()
        return gate
    }

    private fun spawnRipple(x: Double, y: Double, color: String, maxRadius: Double = 64.0) {
        if (ripples.size >= MAX_RIPPLES) ripples.removeAt(0)
        ripples.add(Ripple(x, y, 4.0, maxRadius, 0.85, color))
    }

    private fun loadPreset(name: String) {
        preset = name
        stars.clear()
        planets.clear()
        gates.clear()
        ripples.clear()
        history.clear()
        noteCount = 0

        val panelOpen = !panel.classList.contains("is-collapsed") && width > 960.0
        val cx = if (panelOpen) (width - 260.0) * 0.52 else width * 0.5
        val cy = height * 0.49
        val unit = min(width, height) * 0.24

        when (name) {
            "binary" -> {
                setGravity(1.0)
                setSpeed(1.0)
                setScale("pentatonic")
                setTimbre("glass")
                setBounce(true)

                addStar(cx - unit * 0.56, cy, 0.92, false)
                addStar(cx + unit * 0.56, cy, 0.92, false)

                addGate(cx, cy - unit * 1.15, cx, cy - unit * 0.16, false)
                addGate(cx, cy + unit * 0.16, cx, cy + unit * 1.15, false)
                addGate(cx - unit * 1.45, cy, cx - unit * 0.88, cy, false)
                addGate(cx + unit * 0.88, cy, cx + unit * 1.45, cy, false)

                val p1 = Vec2(cx - unit * 0.56, cy - unit * 0.62)
                val v1 = computeCircularVelocity(p1.x, p1.y)
                addPlanet(p1.x, p1.y, v1.x * 1.12, v1.y * 1.12, 7.6, "#6cd4c5", false)

                val p2 = Vec2(cx + unit * 0.56, cy + unit * 0.7)
                val v2 = computeCircularVelocity(p2.x, p2.y)
                addPlanet(p2.x, p2.y, v2.x * 1.05, v2.y * 1.05, 6.2, "#f5a65b", false)

                val p3 = Vec2(cx, cy - unit * 1.08)
                val v3 = computeCircularVelocity(p3.x, p3.y)
                addPlanet(p3.x, p3.y, v3.x * 0.95, v3.y * 0.95, 8.8, "#7eb6ff", false)

                addPlanet(cx, cy + unit * 0.96, -195.0, -62.0, 5.8, "#ef767a", false)
            }
            "clockwork" -> {
                setGravity(1.1)
                setSpeed(1.0)
                setScale("lydian")
                setTimbre("marimba")
                setBounce(true)

                addStar(cx, cy, 1.45, false)
                for (i in 0 until 6) {
                    val a = i * (PI / 3.0)
                    addGate(
                        cx + cos(a) * unit * 0.28,
                        cy + sin(a) * unit * 0.28,
                        cx + cos(a) * unit * 1.28,
                        cy + sin(a) * unit * 1.28,
                        false
                    )
                }
                val radii = listOf(0.46, 0.7, 0.94, 1.16)
                radii.forEachIndexed { idx, factor ->
                    val angle = idx * 0.95
                    val px = cx + cos(angle) * unit * factor
                    val py = cy + sin(angle) * unit * factor
                    val v = computeCircularVelocity(px, py)
                    addPlanet(px, py, v.x * 1.02, v.y * 1.02, 5.5 + idx * 1.1, PALETTE[idx], false)
                }
            }
            "nebula" -> {
                setGravity(0.55)
                setSpeed(0.75)
                setScale("hirajoshi")
                setTimbre("pad")
                setBounce(true)

                addStar(cx, cy - unit * 0.1, 0.75, false)
                addGate(cx - unit * 1.3, cy - unit * 0.65, cx + unit * 1.3, cy - unit * 0.65, false)
                addGate(cx - unit * 1.3, cy + unit * 0.65, cx + unit * 1.3, cy + unit * 0.65, false)

                for (i in 0 until 4) {
                    val angle = (i / 4.0) * PI * 2.0 + 0.35
                    val dist = unit * (0.65 + (i % 2) * 0.42)
                    val px = cx + cos(angle) * dist
                    val py = cy + sin(angle) * dist
                    val v = computeCircularVelocity(px, py)
                    addPlanet(px, py, v.x * 0.9, v.y * 0.9, 6.2 + (i % 3) * 1.4, PALETTE[i], false)
                }
            }
            "ricochet" -> {
                setGravity(0.2)
                setSpeed(1.1)
                setScale("dorian")
                setTimbre("pluck")
                setBounce(true)

                addStar(cx, cy, 0.32, false)
                addGate(cx - unit * 0.85, cy - unit * 0.9, cx - unit * 0.85, cy + unit * 0.9, false)
                addGate(cx + unit * 0.85, cy - unit * 0.9, cx + unit * 0.85, cy + unit * 0.9, false)
                addGate(cx - unit * 0.75, cy, cx + unit * 0.75, cy, false)

                val speeds = listOf(
                    Triple(215.0, 155.0, 6.0),
                    Triple(-195.0, 185.0, 7.4),
                    Triple(150.0, -235.0, 5.5),
                    Triple(-240.0, -120.0, 8.2),
                    Triple(90.0, 255.0, 6.6)
                )
                speeds.forEachIndexed { i, (vx, vy, r) ->
                    addPlanet(cx + (i - 2) * 32.0, cy + if (i % 2 == 0) -40.0 else 40.0, vx, vy, r, PALETTE[i], false)
                }
            }
        }

        presetButtons.forEach { btn ->
            btn.setAttribute("aria-pressed", if (btn.getAttribute("data-preset") == name) "true" else "false")
        }
        updateStats()
    }

    private fun setGravity(value: Double) {
        gravity = value.coerceIn(0.2, 2.5)
        rangeGravity.value = gravity.toString()
        outGravity.textContent = formatFactor(gravity)
    }

    private fun setSpeed(value: Double) {
        speed = value.coerceIn(0.25, 2.0)
        rangeSpeed.value = speed.toString()
        outSpeed.textContent = formatFactor(speed)
    }

    private fun setScale(value: String) {
        audio.setScale(value)
        selectScale.value = value
    }

    private fun setTimbre(value: String) {
        audio.setTimbre(value)
        selectTimbre.value = value
    }

    private fun setBounce(on: Boolean) {
        bounce = on
        checkBounce.checked = on
    }

    private fun setTool(next: Tool) {
        tool = next
        toolHint.textContent = next.hint
        canvas.style.cursor = when (next) {
            Tool.ERASE -> "not-allowed"
            Tool.STAR -> "grab"
            else -> "crosshair"
        }
        toolButtons.forEach { btn ->
            btn.setAttribute("aria-pressed", if (btn.getAttribute("data-tool") == next.id) "true" else "false")
        }
    }

    private fun toggleAudio(forceOn: Boolean? = null) {
        val target = forceOn ?: !audio.enabled
        audio.setEnabled(target) { active ->
            btnAudio.setAttribute("aria-pressed", if (active) "true" else "false")
            btnAudio.setAttribute("aria-label", if (active) "Mute sound" else "Enable sound")
            btnAudioLabel.textContent = if (active) "Sound On" else "Sound Off"
            if (active) {
                soundPrompt.classList.add("is-hidden")
            }
        }
    }

    private fun ensureAudioOnGesture() {
        if (!audio.enabled) toggleAudio(true)
    }

    private fun segmentsIntersect(
        ax: Double, ay: Double, bx: Double, by: Double,
        cx: Double, cy: Double, dx: Double, dy: Double
    ): Intersection? {
        val rX = bx - ax
        val rY = by - ay
        val sX = dx - cx
        val sY = dy - cy
        val denom = rX * sY - rY * sX
        if (abs(denom) < 1e-6) return null

        val t = ((cx - ax) * sY - (cy - ay) * sX) / denom
        val u = ((cx - ax) * rY - (cy - ay) * rX) / denom
        return if (t in 0.0..1.0 && u in 0.0..1.0) {
            Intersection(ax + t * rX, ay + t * rY, u)
        } else null
    }

    private fun distancePointToSegment(px: Double, py: Double, x1: Double, y1: Double, x2: Double, y2: Double): Double {
        val dx = x2 - x1
        val dy = y2 - y1
        val lenSq = dx * dx + dy * dy
        if (lenSq == 0.0) return hypot(px - x1, py - y1)
        val t = (((px - x1) * dx + (py - y1) * dy) / lenSq).coerceIn(0.0, 1.0)
        return hypot(px - (x1 + t * dx), py - (y1 + t * dy))
    }

    private fun computeAcceleration(x: Double, y: Double): Vec2 {
        var ax = 0.0
        var ay = 0.0
        for (s in stars) {
            val dx = s.x - x
            val dy = s.y - y
            val distSq = dx * dx + dy * dy + SOFTENING * SOFTENING
            val dist = sqrt(distSq)
            val accel = (G_BASE * gravity * s.mass) / distSq
            ax += (dx / dist) * accel
            ay += (dy / dist) * accel
        }
        return Vec2(ax, ay)
    }

    private fun triggerNote(x: Double, y: Double, planet: Planet, speedMag: Double, color: String, isSoft: Boolean) {
        val pan = (x / max(1.0, width)) * 2.0 - 1.0
        val sizeNorm = 1.0 - ((planet.r - 4.5) / 6.0).coerceIn(0.0, 1.0)
        val heightNorm = 1.0 - (y / max(1.0, height)).coerceIn(0.0, 1.0)
        val pitchNorm = sizeNorm * 0.55 + heightNorm * 0.45
        val velNorm = (speedMag / 420.0).coerceIn(0.28, 1.0)

        audio.trigger(pitchNorm, velNorm, pan, isSoft)
        noteCount += 1
        planet.glow = 1.0
        spawnRipple(x, y, color, if (isSoft) 42.0 else 76.0)
        updateStats()
    }

    private fun stepPhysics(dt: Double) {
        val substeps = 4
        val h = (dt * speed) / substeps
        val nowMs = window.performance.now()

        for (step in 0 until substeps) {
            for (p in planets) {
                val prevX = p.x
                val prevY = p.y

                val (ax, ay) = computeAcceleration(p.x, p.y)
                p.vx += ax * h
                p.vy += ay * h

                val spd = hypot(p.vx, p.vy)
                if (spd > 760.0) {
                    p.vx = (p.vx / spd) * 760.0
                    p.vy = (p.vy / spd) * 760.0
                }

                p.x += p.vx * h
                p.y += p.vy * h

                for (s in stars) {
                    val dx = p.x - s.x
                    val dy = p.y - s.y
                    val minD = 20.0 + p.r
                    val d = hypot(dx, dy)
                    if (d < minD && d > 0.001) {
                        val nx = dx / d
                        val ny = dy / d
                        p.x = s.x + nx * minD
                        p.y = s.y + ny * minD
                        val vn = p.vx * nx + p.vy * ny
                        if (vn < 0.0) {
                            p.vx -= 1.85 * vn * nx
                            p.vy -= 1.85 * vn * ny
                            s.pulse = 1.0
                        }
                    }
                }

                if (bounce) {
                    val margin = p.r + 2.0
                    if (p.x < margin) {
                        p.x = margin
                        p.vx = abs(p.vx) * 0.96
                        triggerNote(p.x, p.y, p, hypot(p.vx, p.vy), p.color, true)
                    } else if (p.x > width - margin) {
                        p.x = width - margin
                        p.vx = -abs(p.vx) * 0.96
                        triggerNote(p.x, p.y, p, hypot(p.vx, p.vy), p.color, true)
                    }
                    if (p.y < margin) {
                        p.y = margin
                        p.vy = abs(p.vy) * 0.96
                        triggerNote(p.x, p.y, p, hypot(p.vx, p.vy), p.color, true)
                    } else if (p.y > height - margin) {
                        p.y = height - margin
                        p.vy = -abs(p.vy) * 0.96
                        triggerNote(p.x, p.y, p, hypot(p.vx, p.vy), p.color, true)
                    }
                } else {
                    val pad = 40.0
                    if (p.x < -pad) p.x = width + pad
                    if (p.x > width + pad) p.x = -pad
                    if (p.y < -pad) p.y = height + pad
                    if (p.y > height + pad) p.y = -pad
                }

                for (gate in gates) {
                    val lastHit = p.lastGateHits[gate] ?: 0.0
                    if (nowMs - lastHit < 140.0) continue
                    val hit = segmentsIntersect(prevX, prevY, p.x, p.y, gate.x1, gate.y1, gate.x2, gate.y2)
                    if (hit != null) {
                        p.lastGateHits[gate] = nowMs
                        gate.flash = 1.0
                        val pitchOverride = 1.0 - abs(hit.u - 0.5) * 0.5
                        val pan = (hit.x / max(1.0, width)) * 2.0 - 1.0
                        val speedMag = hypot(p.vx, p.vy)
                        val noteNorm = ((1.0 - (p.r - 4.5) / 6.0) * 0.5 + pitchOverride * 0.45 - 0.1).coerceIn(0.02, 0.99)
                        audio.trigger(noteNorm, (speedMag / 360.0).coerceIn(0.35, 1.0), pan, false)
                        noteCount += 1
                        p.glow = 1.0
                        spawnRipple(hit.x, hit.y, gate.color, 78.0)
                        updateStats()
                    }
                }
            }
        }

        for (p in planets) {
            if (trails) {
                p.trail.add(TrailPoint(p.x, p.y))
                if (p.trail.size > MAX_TRAIL) p.trail.removeAt(0)
            } else if (p.trail.isNotEmpty()) {
                p.trail.clear()
            }
            p.glow = max(0.0, p.glow - dt * 2.4)
        }
    }

    private fun decayEffects(dt: Double) {
        stars.forEach { it.pulse = max(0.0, it.pulse - dt * 2.6) }
        gates.forEach { it.flash = max(0.0, it.flash - dt * 2.4) }
        var i = ripples.size - 1
        while (i >= 0) {
            val rp = ripples[i]
            rp.r += (rp.maxR - rp.r) * min(1.0, dt * 5.2) + dt * 18.0
            rp.alpha -= dt * 1.45
            if (rp.alpha <= 0.01) ripples.removeAt(i)
            i -= 1
        }
    }

    private fun drawPreviewTrajectory() {
        if (!pointer.down) return
        if (tool == Tool.PLANET) {
            val dx = pointer.startX - pointer.x
            val dy = pointer.startY - pointer.y
            if (hypot(dx, dy) > 8.0) {
                ctx.save()
                ctx.strokeStyle = "rgba(108, 212, 197, 0.55)"
                ctx.lineWidth = 1.5
                ctx.setLineDash(arrayOf(5.0, 5.0))
                ctx.beginPath()
                ctx.moveTo(pointer.startX, pointer.startY)
                ctx.lineTo(pointer.x, pointer.y)
                ctx.stroke()
                ctx.setLineDash(emptyArray())

                var sx = pointer.startX
                var sy = pointer.startY
                var vx = dx * 2.1
                var vy = dy * 2.1
                ctx.beginPath()
                ctx.moveTo(sx, sy)
                repeat(42) {
                    val (ax, ay) = computeAcceleration(sx, sy)
                    vx += ax * 0.018
                    vy += ay * 0.018
                    sx += vx * 0.018
                    sy += vy * 0.018
                    ctx.lineTo(sx, sy)
                }
                ctx.strokeStyle = "rgba(238, 242, 246, 0.28)"
                ctx.lineWidth = 1.5
                ctx.stroke()
                ctx.restore()
            }

            ctx.save()
            ctx.beginPath()
            ctx.arc(pointer.startX, pointer.startY, 7.0, 0.0, PI * 2.0)
            ctx.fillStyle = PALETTE[nextColorIdx % PALETTE.size]
            ctx.fill()
            ctx.restore()
        } else if (tool == Tool.GATE) {
            ctx.save()
            ctx.strokeStyle = "rgba(245, 166, 91, 0.85)"
            ctx.lineWidth = 2.5
            ctx.setLineDash(arrayOf(6.0, 5.0))
            ctx.beginPath()
            ctx.moveTo(pointer.startX, pointer.startY)
            ctx.lineTo(pointer.x, pointer.y)
            ctx.stroke()
            ctx.setLineDash(emptyArray())
            ctx.fillStyle = "#f5a65b"
            ctx.beginPath()
            ctx.arc(pointer.startX, pointer.startY, 4.0, 0.0, PI * 2.0)
            ctx.arc(pointer.x, pointer.y, 4.0, 0.0, PI * 2.0)
            ctx.fill()
            ctx.restore()
        }
    }

    private fun render(timeSec: Double) {
        ctx.clearRect(0.0, 0.0, width, height)

        for (b in bgStars) {
            val flicker = if (reducedMotion) 1.0 else 0.72 + 0.28 * sin(timeSec * b.rate + b.twinkle)
            ctx.fillStyle = "rgba(218, 228, 242, ${b.a * flicker})"
            ctx.beginPath()
            ctx.arc(b.x, b.y, b.r, 0.0, PI * 2.0)
            ctx.fill()
        }

        for (g in gates) {
            ctx.save()
            ctx.lineCap = CanvasLineCap.ROUND
            if (g.flash > 0.02) {
                ctx.strokeStyle = g.color
                ctx.globalAlpha = g.flash * 0.45
                ctx.lineWidth = 8.0 + g.flash * 10.0
                ctx.beginPath()
                ctx.moveTo(g.x1, g.y1)
                ctx.lineTo(g.x2, g.y2)
                ctx.stroke()
            }
            ctx.globalAlpha = 0.45 + g.flash * 0.55
            ctx.strokeStyle = if (g.flash > 0.15) g.color else "rgba(214, 224, 238, 0.52)"
            ctx.lineWidth = 2.0 + g.flash * 1.4
            ctx.beginPath()
            ctx.moveTo(g.x1, g.y1)
            ctx.lineTo(g.x2, g.y2)
            ctx.stroke()

            ctx.globalAlpha = 0.9
            ctx.fillStyle = g.color
            ctx.beginPath()
            ctx.arc(g.x1, g.y1, 3.2, 0.0, PI * 2.0)
            ctx.arc(g.x2, g.y2, 3.2, 0.0, PI * 2.0)
            ctx.fill()
            ctx.restore()
        }

        for (rp in ripples) {
            ctx.save()
            ctx.strokeStyle = rp.color
            ctx.globalAlpha = max(0.0, rp.alpha)
            ctx.lineWidth = 1.6
            ctx.beginPath()
            ctx.arc(rp.x, rp.y, rp.r, 0.0, PI * 2.0)
            ctx.stroke()
            ctx.restore()
        }

        for (s in stars) {
            val outerR = 46.0 + s.mass * 24.0 + s.pulse * 16.0
            val grad = ctx.createRadialGradient(s.x, s.y, 4.0, s.x, s.y, outerR)
            grad.addColorStop(0.0, "rgba(255, 229, 184, 0.95)")
            grad.addColorStop(0.24, "rgba(245, 166, 91, 0.42)")
            grad.addColorStop(0.65, "rgba(245, 166, 91, 0.08)")
            grad.addColorStop(1.0, "rgba(245, 166, 91, 0)")
            ctx.fillStyle = grad
            ctx.beginPath()
            ctx.arc(s.x, s.y, outerR, 0.0, PI * 2.0)
            ctx.fill()

            ctx.strokeStyle = "rgba(245, 166, 91, 0.16)"
            ctx.lineWidth = 1.0
            ctx.beginPath()
            ctx.arc(s.x, s.y, 34.0 + s.mass * 26.0, 0.0, PI * 2.0)
            ctx.stroke()

            ctx.fillStyle = "#fff3d6"
            ctx.beginPath()
            ctx.arc(s.x, s.y, 7.0 + s.mass * 4.5 + s.pulse * 3.0, 0.0, PI * 2.0)
            ctx.fill()
        }

        if (trails) {
            for (p in planets) {
                val len = p.trail.size
                if (len < 2) continue
                ctx.save()
                ctx.lineCap = CanvasLineCap.ROUND
                ctx.lineJoin = CanvasLineJoin.ROUND
                for (i in 1 until len) {
                    val ratio = i.toDouble() / len.toDouble()
                    ctx.strokeStyle = p.color
                    ctx.globalAlpha = ratio * 0.42
                    ctx.lineWidth = p.r * 0.72 * ratio
                    ctx.beginPath()
                    ctx.moveTo(p.trail[i - 1].x, p.trail[i - 1].y)
                    ctx.lineTo(p.trail[i].x, p.trail[i].y)
                    ctx.stroke()
                }
                ctx.restore()
            }
        }

        for (p in planets) {
            if (p.glow > 0.05) {
                val haloR = p.r * (3.2 + p.glow * 1.4)
                val halo = ctx.createRadialGradient(p.x, p.y, p.r * 0.5, p.x, p.y, haloR)
                halo.addColorStop(0.0, p.color)
                halo.addColorStop(1.0, "rgba(0,0,0,0)")
                ctx.save()
                ctx.globalAlpha = 0.25 + p.glow * 0.45
                ctx.fillStyle = halo
                ctx.beginPath()
                ctx.arc(p.x, p.y, haloR, 0.0, PI * 2.0)
                ctx.fill()
                ctx.restore()
            }
            ctx.fillStyle = p.color
            ctx.beginPath()
            ctx.arc(p.x, p.y, p.r, 0.0, PI * 2.0)
            ctx.fill()

            ctx.fillStyle = "rgba(255, 255, 255, 0.55)"
            ctx.beginPath()
            ctx.arc(p.x - p.r * 0.28, p.y - p.r * 0.28, p.r * 0.28, 0.0, PI * 2.0)
            ctx.fill()
        }

        drawPreviewTrajectory()
    }

    private fun loop(timestamp: Double) {
        if (lastFrameTime == 0.0) lastFrameTime = timestamp
        val rawDt = (timestamp - lastFrameTime) / 1000.0
        lastFrameTime = timestamp
        val dt = rawDt.coerceIn(0.001, 0.035)

        if (!paused) stepPhysics(dt)
        decayEffects(dt)
        render(timestamp / 1000.0)

        rafId = window.requestAnimationFrame(::loop)
    }

    private fun pointerPos(ev: PointerEvent): Vec2 {
        val rect = canvas.getBoundingClientRect()
        return Vec2(ev.clientX - rect.left, ev.clientY - rect.top)
    }

    private fun eraseNearest(x: Double, y: Double) {
        var bestType: String? = null
        var bestIdx = -1
        var bestDist = 34.0

        planets.forEachIndexed { idx, p ->
            val d = hypot(p.x - x, p.y - y) - p.r
            if (d < bestDist) {
                bestType = "planet"; bestIdx = idx; bestDist = d
            }
        }
        stars.forEachIndexed { idx, s ->
            val d = hypot(s.x - x, s.y - y) - 14.0
            if (d < bestDist) {
                bestType = "star"; bestIdx = idx; bestDist = d
            }
        }
        gates.forEachIndexed { idx, g ->
            val d = distancePointToSegment(x, y, g.x1, g.y1, g.x2, g.y2)
            if (d < bestDist) {
                bestType = "gate"; bestIdx = idx; bestDist = d
            }
        }

        when (bestType) {
            "planet" -> planets.removeAt(bestIdx)
            "star" -> stars.removeAt(bestIdx)
            "gate" -> {
                val removed = gates.removeAt(bestIdx)
                planets.forEach { it.lastGateHits.remove(removed) }
            }
        }
        if (bestType != null) {
            spawnRipple(x, y, "#ef767a", 42.0)
            updateStats()
        }
    }

    private fun randomBurst() {
        ensureAudioOnGesture()
        val cx = width * 0.48
        val cy = height * 0.5
        repeat(4) {
            val angle = Random.nextDouble() * PI * 2.0
            val dist = 80.0 + Random.nextDouble() * min(width, height) * 0.25
            val px = (cx + cos(angle) * dist).coerceIn(40.0, max(40.0, width - 40.0))
            val py = (cy + sin(angle) * dist).coerceIn(80.0, max(80.0, height - 90.0))
            val v = computeCircularVelocity(px, py)
            val jitter = 0.85 + Random.nextDouble() * 0.35
            addPlanet(px, py, v.x * jitter, v.y * jitter)
            spawnRipple(px, py, PALETTE[(nextColorIdx - 1) % PALETTE.size], 48.0)
        }
        showToast("Launched 4 orbiting planets")
    }

    private fun undoLast() {
        while (history.isNotEmpty()) {
            val removed = when (val item = history.removeAt(history.lastIndex)) {
                is HistoryEntry.AddedPlanet -> if (planets.remove(item.ref)) "planet" else null
                is HistoryEntry.AddedStar -> if (stars.remove(item.ref)) "star" else null
                is HistoryEntry.AddedGate -> {
                    if (gates.remove(item.ref)) {
                        planets.forEach { it.lastGateHits.remove(item.ref) }
                        "gate"
                    } else null
                }
            }
            if (removed != null) {
                updateStats()
                showToast("Removed last $removed")
                return
            }
        }
        if (planets.isNotEmpty()) {
            planets.removeAt(planets.lastIndex)
            updateStats()
            showToast("Removed last planet")
        }
    }

    private fun clearCanvas() {
        val now = window.performance.now()
        if (planets.isEmpty() && gates.isEmpty() && stars.isNotEmpty()) {
            stars.clear()
            history.clear()
            updateStats()
            showToast("Cleared all stars")
            return
        }
        if (now < clearConfirmUntil) {
            planets.clear()
            gates.clear()
            stars.clear()
            history.clear()
            clearConfirmUntil = 0.0
            updateStats()
            showToast("Cleared entire cosmos")
            return
        }
        planets.clear()
        gates.clear()
        history.clear()
        clearConfirmUntil = now + 2600.0
        updateStats()
        showToast("Cleared planets & gates (tap again for stars)")
    }

    private fun togglePause() {
        paused = !paused
        btnPlay.setAttribute("aria-pressed", if (paused) "true" else "false")
        btnPlay.setAttribute("aria-label", if (paused) "Resume simulation" else "Pause simulation")
        btnPlayLabel.textContent = if (paused) "Play" else "Pause"
    }

    private fun encodeShareUrl(): String {
        val starsJson = stars.joinToString(",") { s ->
            "[${((s.x / width) * 1000).roundToInt() / 1000.0},${((s.y / height) * 1000).roundToInt() / 1000.0},${(s.mass * 100).roundToInt() / 100.0}]"
        }
        val gatesJson = gates.joinToString(",") { g ->
            "[${((g.x1 / width) * 1000).roundToInt() / 1000.0},${((g.y1 / height) * 1000).roundToInt() / 1000.0},${((g.x2 / width) * 1000).roundToInt() / 1000.0},${((g.y2 / height) * 1000).roundToInt() / 1000.0}]"
        }
        val planetsJson = planets.joinToString(",") { p ->
            "[${((p.x / width) * 1000).roundToInt() / 1000.0},${((p.y / height) * 1000).roundToInt() / 1000.0},${p.vx.roundToInt()},${p.vy.roundToInt()},${(p.r * 10).roundToInt() / 10.0},\"${p.color}\"]"
        }
        val json = """{"s":"${audio.scaleKey}","t":"${audio.timbre}","g":${(gravity * 100).roundToInt() / 100.0},"v":${(speed * 100).roundToInt() / 100.0},"r":${(audio.reverbMix * 100).roundToInt() / 100.0},"b":${if (bounce) 1 else 0},"stars":[$starsJson],"gates":[$gatesJson],"planets":[$planetsJson]}"""
        val encoded = window.btoa(json)
        val base = window.location.href.substringBefore("#")
        return "$base#c=$encoded"
    }

    private fun tryLoadFromHash(): Boolean {
        val hash = window.location.hash
        if (!hash.startsWith("#c=")) return false
        return try {
            val raw = window.atob(hash.removePrefix("#c="))
            val data: dynamic = JSON.parse(raw)
            if (data.stars == null || data.planets == null) return false

            stars.clear()
            planets.clear()
            gates.clear()
            history.clear()

            setScale((data.s as? String) ?: "pentatonic")
            setTimbre((data.t as? String) ?: "glass")
            setGravity((data.g as? Number)?.toDouble() ?: 1.0)
            setSpeed((data.v as? Number)?.toDouble() ?: 1.0)
            setBounce((data.b as? Number)?.toInt() != 0)
            (data.r as? Number)?.toDouble()?.let { rv ->
                audio.setReverb(rv)
                rangeReverb.value = rv.toString()
                outReverb.textContent = "${(rv * 100).roundToInt()}%"
            }

            val starArr = data.stars
            val starLen = min(MAX_STARS, starArr.length as Int)
            for (i in 0 until starLen) {
                val item = starArr[i]
                addStar((item[0] as Number).toDouble() * width, (item[1] as Number).toDouble() * height, (item[2] as? Number)?.toDouble() ?: 1.0, false)
            }
            if (data.gates != null) {
                val gateArr = data.gates
                val gateLen = min(MAX_GATES, gateArr.length as Int)
                for (i in 0 until gateLen) {
                    val item = gateArr[i]
                    addGate(
                        (item[0] as Number).toDouble() * width,
                        (item[1] as Number).toDouble() * height,
                        (item[2] as Number).toDouble() * width,
                        (item[3] as Number).toDouble() * height,
                        false
                    )
                }
            }
            val planetArr = data.planets
            val planetLen = min(MAX_PLANETS, planetArr.length as Int)
            for (i in 0 until planetLen) {
                val item = planetArr[i]
                addPlanet(
                    (item[0] as Number).toDouble() * width,
                    (item[1] as Number).toDouble() * height,
                    (item[2] as? Number)?.toDouble() ?: 0.0,
                    (item[3] as? Number)?.toDouble() ?: 0.0,
                    (item[4] as? Number)?.toDouble() ?: 6.0,
                    item[5] as? String,
                    false
                )
            }
            presetButtons.forEach { it.setAttribute("aria-pressed", "false") }
            updateStats()
            showToast("Loaded shared orbit")
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun bindEvents() {
        canvas.addEventListener("pointerdown", { raw: Event ->
            val ev = raw.unsafeCast<PointerEvent>()
            if (ev.button.toInt() != 0 && ev.pointerType == "mouse") return@addEventListener
            ensureAudioOnGesture()
            canvas.setPointerCapture(ev.pointerId)
            val pos = pointerPos(ev)
            pointer.down = true
            pointer.id = ev.pointerId
            pointer.startX = pos.x
            pointer.startY = pos.y
            pointer.x = pos.x
            pointer.y = pos.y
            pointer.dragStar = null

            if (tool == Tool.STAR) {
                val hit = stars.firstOrNull { hypot(it.x - pos.x, it.y - pos.y) < 32.0 }
                if (hit != null) {
                    pointer.dragStar = hit
                    canvas.style.cursor = "grabbing"
                } else {
                    addStar(pos.x, pos.y, 0.95)
                    spawnRipple(pos.x, pos.y, "#f5a65b", 64.0)
                }
            } else if (tool == Tool.ERASE) {
                eraseNearest(pos.x, pos.y)
            }
        })

        canvas.addEventListener("pointermove", { raw: Event ->
            val ev = raw.unsafeCast<PointerEvent>()
            if (!pointer.down || ev.pointerId != pointer.id) return@addEventListener
            val pos = pointerPos(ev)
            pointer.x = pos.x
            pointer.y = pos.y
            if (tool == Tool.STAR) {
                pointer.dragStar?.let { s ->
                    s.x = pos.x
                    s.y = pos.y
                }
            }
        })

        val endPointer: (Event) -> Unit = { raw: Event ->
            val ev = raw.unsafeCast<PointerEvent>()
            if (pointer.down && ev.pointerId == pointer.id) {
                val pos = pointerPos(ev)
                val dx = pointer.startX - pos.x
                val dy = pointer.startY - pos.y
                val dragDist = hypot(dx, dy)

                when (tool) {
                    Tool.PLANET -> {
                        if (dragDist > 10.0) {
                            addPlanet(pointer.startX, pointer.startY, dx * 2.1, dy * 2.1)
                        } else {
                            val v = computeCircularVelocity(pos.x, pos.y)
                            addPlanet(pos.x, pos.y, v.x, v.y)
                        }
                    }
                    Tool.GATE -> if (dragDist > 22.0) {
                        addGate(pointer.startX, pointer.startY, pos.x, pos.y)
                    }
                    Tool.STAR -> canvas.style.cursor = "grab"
                    Tool.ERASE -> Unit
                }

                pointer.down = false
                pointer.id = null
                pointer.dragStar = null
                if (canvas.hasPointerCapture(ev.pointerId)) {
                    canvas.releasePointerCapture(ev.pointerId)
                }
            }
        }

        canvas.addEventListener("pointerup", endPointer)
        canvas.addEventListener("pointercancel", endPointer)
        canvas.addEventListener("keydown", { raw: Event ->
            val ev = raw.unsafeCast<KeyboardEvent>()
            if (ev.key == "Enter") {
                ev.preventDefault()
                randomBurst()
            }
        })

        btnAudio.addEventListener("click", { toggleAudio() })
        btnStartAudio.addEventListener("click", { toggleAudio(true) })

        btnTogglePanel.addEventListener("click", {
            val collapsed = panel.classList.toggle("is-collapsed")
            btnTogglePanel.setAttribute("aria-expanded", if (collapsed) "false" else "true")
        })

        btnHelp.addEventListener("click", { helpDialog.showModal() })
        btnCloseHelp.addEventListener("click", { helpDialog.close() })
        helpDialog.addEventListener("click", { ev ->
            if (ev.target == helpDialog) helpDialog.close()
        })

        toolButtons.forEach { btn ->
            btn.addEventListener("click", {
                setTool(Tool.fromId(btn.getAttribute("data-tool") ?: "planet"))
            })
        }

        presetButtons.forEach { btn ->
            btn.addEventListener("click", {
                ensureAudioOnGesture()
                val key = btn.getAttribute("data-preset") ?: "binary"
                loadPreset(key)
                showToast("Loaded ${btn.textContent}")
            })
        }

        selectScale.addEventListener("change", { audio.setScale(selectScale.value) })
        selectTimbre.addEventListener("change", { audio.setTimbre(selectTimbre.value) })

        rangeReverb.addEventListener("input", {
            val v = rangeReverb.value.toDoubleOrNull() ?: 0.55
            audio.setReverb(v)
            outReverb.textContent = "${(v * 100).roundToInt()}%"
        })
        rangeVolume.addEventListener("input", {
            val v = rangeVolume.value.toDoubleOrNull() ?: 0.7
            audio.setVolume(v)
            outVolume.textContent = "${(v * 100).roundToInt()}%"
        })
        rangeGravity.addEventListener("input", { setGravity(rangeGravity.value.toDoubleOrNull() ?: 1.0) })
        rangeSpeed.addEventListener("input", { setSpeed(rangeSpeed.value.toDoubleOrNull() ?: 1.0) })
        checkTrails.addEventListener("change", { trails = checkTrails.checked })
        checkBounce.addEventListener("change", { bounce = checkBounce.checked })

        btnRandom.addEventListener("click", { randomBurst() })
        btnShare.addEventListener("click", {
            val url = encodeShareUrl()
            window.history.replaceState(null, "", url)
            val clip: dynamic = window.navigator.asDynamic().clipboard
            if (clip != null && clip != undefined && clip.writeText != undefined) {
                clip.writeText(url).then(
                    { showToast("Share link copied to clipboard") },
                    { showToast("Updated URL bar with share link") }
                )
            } else {
                showToast("Updated URL bar with share link")
            }
        })
        btnPlay.addEventListener("click", { togglePause() })
        btnUndo.addEventListener("click", { undoLast() })
        btnClear.addEventListener("click", { clearCanvas() })

        window.addEventListener("keydown", { raw: Event ->
            val ev = raw.unsafeCast<KeyboardEvent>()
            val tag = (ev.target as? Element)?.tagName?.uppercase()
            if (tag == "INPUT" || tag == "SELECT" || tag == "TEXTAREA") return@addEventListener
            if (ev.metaKey || ev.ctrlKey || ev.altKey) return@addEventListener

            when (ev.key.lowercase()) {
                " " -> { ev.preventDefault(); togglePause() }
                "1" -> setTool(Tool.PLANET)
                "2" -> setTool(Tool.STAR)
                "3" -> setTool(Tool.GATE)
                "4" -> setTool(Tool.ERASE)
                "m" -> toggleAudio()
                "r" -> randomBurst()
                "z" -> undoLast()
                "c" -> clearCanvas()
                "?" -> if (helpDialog.open) helpDialog.close() else helpDialog.showModal()
            }
        })

        window.addEventListener("resize", { resizeCanvas() })
        window.addEventListener("orientationchange", {
            window.setTimeout({ resizeCanvas() }, 120)
        })
    }
}

fun main() {
    OrbitronApp().start()
}
