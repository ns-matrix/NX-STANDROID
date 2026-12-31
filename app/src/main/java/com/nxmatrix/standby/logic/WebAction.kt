package com.nxmatrix.standby.logic

enum class WebAction {
    UP, DOWN, TOP, BOTTOM, AUTO, STOP;

    companion object {
        fun parse(words: String): WebAction? {
            val text = words.trim().lowercase().trimEnd('.', '!')
                .replace(Regex(" (the )?(web ?page|page|website)"), "")
            return when (text) {
                "scroll up" -> UP
                "scroll down" -> DOWN
                "scroll to top", "scroll to the top" -> TOP
                "scroll to bottom", "scroll to the bottom" -> BOTTOM
                "auto scroll", "start scrolling", "scroll automatically" -> AUTO
                "stop scrolling", "stop scroll" -> STOP
                else -> null
            }
        }
    }
}
