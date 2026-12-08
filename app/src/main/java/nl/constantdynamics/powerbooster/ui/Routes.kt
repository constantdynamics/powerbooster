package nl.constantdynamics.powerbooster.ui

import nl.constantdynamics.powerbooster.planner.Choice

/** Opens the exercise screen for a planned moment, an option of a moment, or a quick win from the energizer. */
data class ExerciseRequest(
    val exerciseId: String,
    val momentId: String? = null,
    val choice: Choice? = null,
    val energizer: Boolean = false,
)
