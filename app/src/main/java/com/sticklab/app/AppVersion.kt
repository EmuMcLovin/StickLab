package com.sticklab.app

// Version von StickLab, wie sie im Namen eines GitHub-Releases ("v2.1-beta1") und in der App ("2.1-beta1") steht.
// Nur Rechnung, ohne Android-Teile (geprüft auf dem Laptop: AppVersionTest).
// numbers = die Zahlen vor dem Bindestrich; beta = Nummer der Testversion, null = fertige Version
data class AppVersion(private val numbers: List<Int>, val beta: Int?) : Comparable<AppVersion> {

    val isBeta: Boolean get() = beta != null

    // Erst die Zahlen von links nach rechts (fehlende zählen als 0, also 2.1 = 2.1.0).
    // Bei gleichen Zahlen ist die fertige Version neuer als jede Testversion: 2.1-beta1 < 2.1-beta2 < 2.1
    override fun compareTo(other: AppVersion): Int {
        for (position in 0 until maxOf(numbers.size, other.numbers.size)) {
            val difference = numberAt(position).compareTo(other.numberAt(position))
            if (difference != 0) return difference
        }
        return (beta ?: FINISHED).compareTo(other.beta ?: FINISHED)
    }

    private fun numberAt(position: Int): Int = numbers.getOrElse(position) { 0 }

    companion object {
        // Rang der fertigen Version, höher als jede Beta-Nummer
        private const val FINISHED = Int.MAX_VALUE

        // Höchstens 4 Zahlen mit je höchstens 4 Ziffern: mehr braucht StickLab nie, und so läuft keine Zahl über
        private val FORMAT = Regex("^v?(\\d{1,4}(?:\\.\\d{1,4}){0,3})(?:-beta(\\d{1,4}))?$")

        // null = Text hat ein anderes Format. Eine solche Version wird nie angeboten
        fun parse(text: String?): AppVersion? {
            val match = FORMAT.find(text.orEmpty().trim()) ?: return null
            val (numbers, beta) = match.destructured
            return AppVersion(numbers.split('.').map(String::toInt), beta.toIntOrNull())
        }
    }
}
