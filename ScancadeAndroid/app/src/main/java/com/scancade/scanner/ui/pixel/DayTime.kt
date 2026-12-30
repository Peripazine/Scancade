package com.scancade.scanner.ui.pixel

// This file is the same in both apps.

/** Which sky is above the robot on the main screen. */
enum class DayTime {
    MORNING, DAY, EVENING, NIGHT;

    companion object {
        fun at(hour: Int): DayTime = when (hour) {
            in 5..9 -> MORNING
            in 10..16 -> DAY
            in 17..18 -> EVENING
            else -> NIGHT
        }
    }
}

/** How the main screen greets people. */
fun greetingAt(hour: Int): String = when (hour) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    else -> "Good evening"
}
