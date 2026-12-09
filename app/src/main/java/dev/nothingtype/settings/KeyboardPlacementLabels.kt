package dev.nothingtype.settings

import dev.nothingtype.R

internal val KeyboardPlacement.label: Int
    get() = when (this) {
        KeyboardPlacement.DOCKED -> R.string.keyboard_docked
        KeyboardPlacement.LEFT -> R.string.keyboard_one_hand_left
        KeyboardPlacement.RIGHT -> R.string.keyboard_one_hand_right
        KeyboardPlacement.FLOATING -> R.string.keyboard_floating
    }
