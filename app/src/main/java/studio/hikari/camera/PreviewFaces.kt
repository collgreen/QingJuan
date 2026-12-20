package studio.hikari.camera

import kotlin.math.abs

/** One detector thread publishes immutable snapshots. The GL thread samples them at frame time. */
internal class PreviewFaces {
    private data class Track(
        val target: Portrait,
        val start: Portrait?,
        val received: Long,
        val captured: Long
    ) {
        fun at(time: Long): Portrait? {
            val age = time - captured
            if (age >= 640) return null
            // One missed 200 ms update is common. Keep the effect briefly, then let it expire.
            val gain = 1f - ease((age - 360) / 280f)
            val t = ease((time - received) / 200f)
            fun blend(from: Float?, to: Float): Float = gain*((from ?: 0f)*(1f-t) + to*t)
            // Lost landmarks may be reported at the box centre. Keep the last
            // valid anchors while the corresponding local light fades out.
            val anchor = if (start!=null && target.detail[3]==0f) start else target
            val detail = anchor.detail.copyOf()
            for (i in 2..3) detail[i] = blend(start?.detail?.get(i),target.detail[i])
            val light = FloatArray(4) { blend(start?.light?.get(it),target.light[it]) }
            return target.copy(eyes = anchor.eyes,detail = detail,light = light)
        }

        private fun ease(value: Float): Float {
            val x = value.coerceIn(0f, 1f)
            return x * x * (3f - 2f * x)
        }
    }

    @Volatile private var tracks = emptyList<Track>()

    fun update(next: List<Portrait>, captured: Long, receivedAt: Long) {
        if (receivedAt - captured > 300 || next.isEmpty()) return
        val remaining = tracks.filter { receivedAt - it.captured < 640 }.toMutableList()
        val matched = next.map { face ->
            val box = face.box
            fun distance(track: Track): Float {
                val old = track.target.box
                return abs(box[0] - old[0]) / old[2] + abs(box[1] - old[1]) / old[3]
            }
            val prior = remaining.minByOrNull(::distance)?.takeIf { distance(it) < .8f }
            val previous = prior?.let { remaining.remove(it); it.at(receivedAt) }
            // Damp only small changes in location. Follow intentional motion immediately.
            val target = if (prior != null && distance(prior) < .16f) {
                face.copy(box = FloatArray(4) { box[it] * .55f + prior.target.box[it] * .45f })
            } else face
            Track(target, previous, receivedAt, captured)
        }
        tracks = (matched + remaining).take(6)
    }

    fun at(now: Long): List<Portrait> = tracks.mapNotNull { it.at(now) }
}
