package fr.minot.update

data class SemanticVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: String? = null,
) : Comparable<SemanticVersion> {
    override fun compareTo(other: SemanticVersion): Int {
        val majorComparison = major.compareTo(other.major)
        if (majorComparison != 0) return majorComparison
        val minorComparison = minor.compareTo(other.minor)
        if (minorComparison != 0) return minorComparison
        val patchComparison = patch.compareTo(other.patch)
        if (patchComparison != 0) return patchComparison
        return when {
            preRelease == other.preRelease -> 0
            preRelease == null -> 1
            other.preRelease == null -> -1
            // « beta.10 » vient après « beta.9 ».
            else -> preRelease.split('.').zip(other.preRelease.split('.')).firstNotNullOfOrNull { (a, b) ->
                val x = a.toIntOrNull(); val y = b.toIntOrNull()
                (if (x != null && y != null) x.compareTo(y) else a.compareTo(b)).takeIf { it != 0 }
            } ?: preRelease.length.compareTo(other.preRelease.length)
        }
    }
}

object VersionComparator {
    fun isNewer(candidate: String, current: String): Boolean {
        val candidateVersion = parse(candidate) ?: return false
        val currentVersion = parse(current) ?: return false
        return candidateVersion > currentVersion
    }

    fun parse(value: String): SemanticVersion? {
        val normalized = value.trim().removePrefix("v").removePrefix("V")
        if (normalized.isEmpty()) return null
        val withoutBuild = normalized.substringBefore('+')
        val core = withoutBuild.substringBefore('-')
        val preRelease = withoutBuild.substringAfter('-', "").ifEmpty { null }
        val parts = core.split('.')
        if (parts.size != 3 || parts.any { part ->
            part.isEmpty() || part.any { character -> character !in '0'..'9' }
        }) {
            return null
        }
        val numbers = parts.map { it.toIntOrNull() ?: return null }
        return SemanticVersion(numbers[0], numbers[1], numbers[2], preRelease)
    }
}
