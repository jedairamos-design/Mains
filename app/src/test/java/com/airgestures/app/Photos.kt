package com.airgestures.app

/**
 * Hand points read from labelled photos (MediaPipe's rock-paper-scissors sample and its test
 * images). Each photo was placed in a 480x640 frame at two sizes and read by the hand model this
 * app ships. Each row of hands.csv is label, photo@size, then 21 x,y pairs.
 */
object Photos {
    val byLabel: Map<String, List<Pair<String, Hand>>> =
        javaClass.getResourceAsStream("/hands.csv")!!.bufferedReader().readLines()
            .map { it.split(",") }
            .groupBy({ it[0] }) { row -> row[1] to Hand(FloatArray(42) { row[it + 2].toFloat() }) }

    /** The larger of the two sizes. */
    fun near(label: String) = byLabel.getValue(label).first { it.first.endsWith("@1.0") }.second

    val poses: Map<Pose, Hand> = mapOf(
        Pose.OPEN_PALM to byLabel.getValue("paper").first { it.second.pose == Pose.OPEN_PALM }.second,
        Pose.PINCH to near("pinch"),
        Pose.POINT to near("pointing_up"),
        Pose.THUMBS_UP to near("thumbs_up"),
        Pose.FIST to near("fist"),
    )
}

/** The same hand shifted by a number of palms, in picture directions: x to the picture's right, y down. */
fun Hand.moved(x: Float, y: Float) = Hand(FloatArray(42) { xy[it] + palm * if (it % 2 == 0) x else y })
