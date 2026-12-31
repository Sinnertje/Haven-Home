package nl.ourhaven.home

/** Rekent meetpunten uit Home Assistant om naar verbruik per vakje (uur of dag). */
object Verbruik {
    class Punt(val tijd: Long, val waarde: Double?)

    /**
     * Stroom in watt (negatief = terug het net op). Elke waarde geldt tot het volgende punt.
     * Geeft per vakje de kWh uit het net en terug naar het net.
     */
    fun stroom(punten: List<Punt>, grenzen: LongArray, eind: Long): Pair<DoubleArray, DoubleArray> {
        val uit = DoubleArray(grenzen.size - 1)
        val terug = DoubleArray(grenzen.size - 1)
        for (i in punten.indices) {
            val watt = punten[i].waarde ?: continue
            val van = punten[i].tijd
            val tot = minOf(if (i + 1 < punten.size) punten[i + 1].tijd else eind, eind)
            for (v in uit.indices) {
                val duur = minOf(tot, grenzen[v + 1]) - maxOf(van, grenzen[v])
                if (duur <= 0) continue
                val kwh = Math.abs(watt) * duur / 3_600_000.0 / 1000.0
                if (watt >= 0) uit[v] += kwh else terug[v] += kwh
            }
        }
        return uit to terug
    }

    /** Gas is een oplopende meterstand: elke stijging telt bij het vakje waarin hij gemeten is. */
    fun gas(punten: List<Punt>, grenzen: LongArray): DoubleArray {
        val result = DoubleArray(grenzen.size - 1)
        var vorige: Double? = null
        for (punt in punten) {
            val stand = punt.waarde ?: continue
            val verschil = vorige?.let { stand - it } ?: 0.0
            vorige = stand
            if (verschil <= 0) continue
            val vak = result.indices.firstOrNull { punt.tijd >= grenzen[it] && punt.tijd < grenzen[it + 1] } ?: continue
            result[vak] += verschil
        }
        return result
    }
}
