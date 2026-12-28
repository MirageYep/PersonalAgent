package io.github.mirageyep.personalagent.domain.schedule

/** Lets work go on while no screen of Cupcake shows (PLAN §9.5.2); `data/background` does it. */
interface BackgroundWork {
    /** Runs [block] while Android leaves Cupcake its network. False, without running it, when Android refuses. */
    suspend fun keep(id: String, block: suspend () -> Unit): Boolean
}
