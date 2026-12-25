package com.airgestures.app

import java.util.zip.GZIPInputStream

/**
 * Moving hands as the hand model really sees them. Photos were moved across a 480x640 picture with
 * the blur a phone camera would add, at 15 to 30 frames a second, and played to the model this app
 * ships. Unlike tidy made-up paths, these have smeared shapes and frames where the hand is lost.
 *
 * Each row of moves.csv.gz is what happens, a name, milliseconds, then 21 x,y pairs or nothing.
 */
object Recordings {
    class Clip(val name: String, val frames: List<Pair<Long, Hand?>>)

    val byKind: Map<String, List<Clip>> =
        GZIPInputStream(javaClass.getResourceAsStream("/moves.csv.gz")!!).bufferedReader().readLines()
            .map { it.split(",") }
            .groupBy { it[0] to it[1] }
            .map { (key, rows) ->
                key.first to Clip(key.second, rows.map { row ->
                    row[2].toLong() to if (row.size < 45) null else Hand(FloatArray(42) { row[it + 3].toFloat() })
                })
            }
            .groupBy({ it.first }, { it.second })
}
