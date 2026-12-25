package orbitron

data class Vec2(val x: Double, val y: Double)

data class TrailPoint(val x: Double, val y: Double)

data class Star(
    var x: Double,
    var y: Double,
    val mass: Double = 1.0,
    var pulse: Double = 0.0
)

data class Gate(
    val x1: Double,
    val y1: Double,
    val x2: Double,
    val y2: Double,
    val len: Double,
    val color: String,
    var flash: Double = 0.0
)

data class Planet(
    var x: Double,
    var y: Double,
    var vx: Double,
    var vy: Double,
    val r: Double,
    val color: String,
    var glow: Double = 0.9,
    val trail: MutableList<TrailPoint> = mutableListOf(),
    val lastGateHits: MutableMap<Gate, Double> = mutableMapOf()
)

data class Ripple(
    val x: Double,
    val y: Double,
    var r: Double,
    val maxR: Double,
    var alpha: Double,
    val color: String
)

data class BgStar(
    val x: Double,
    val y: Double,
    val r: Double,
    val a: Double,
    val twinkle: Double,
    val rate: Double
)

enum class Tool(val id: String, val hint: String) {
    PLANET("planet", "Tap or click to orbit · Drag to slingshot"),
    STAR("star", "Tap to add gravity star · Drag existing star to move"),
    GATE("gate", "Drag to draw a harmonic chime gate"),
    ERASE("erase", "Tap near a planet, star, or gate to remove");

    companion object {
        fun fromId(id: String): Tool = entries.firstOrNull { it.id == id } ?: PLANET
    }
}

sealed class HistoryEntry {
    data class AddedPlanet(val ref: Planet) : HistoryEntry()
    data class AddedStar(val ref: Star) : HistoryEntry()
    data class AddedGate(val ref: Gate) : HistoryEntry()
}

data class PointerState(
    var down: Boolean = false,
    var id: Int? = null,
    var startX: Double = 0.0,
    var startY: Double = 0.0,
    var x: Double = 0.0,
    var y: Double = 0.0,
    var dragStar: Star? = null
)

data class Intersection(val x: Double, val y: Double, val u: Double)
