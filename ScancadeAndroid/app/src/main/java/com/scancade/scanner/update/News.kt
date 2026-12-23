package com.scancade.scanner.update

/**
 * What changed in one version, a short line for each thing. Each app has its own whats-new.txt with the news of its
 * last versions, and latest.json brings those of a newer version. This file is the same in both apps.
 */
data class News(val version: String, val lines: List<String>) {
    companion object {
        /** So many versions are shown; what is older has been read long ago. */
        const val MOST = 5

        /**
         * Reads whats-new.txt: a version on a line of its own, then what changed in it, each line beginning with "- ".
         * The newest is first, and only the [MOST] newest are returned. Whatever else there is, perhaps from a later
         * Scancade, is left out.
         */
        fun read(text: String): List<News> {
            val all = ArrayList<Pair<String, ArrayList<String>>>()
            for (line in text.lines().map { it.trim().removePrefix("\uFEFF") }) {
                if (Updates.isVersion(line)) all += line to ArrayList()
                else if (line.startsWith("- ")) all.lastOrNull()?.second?.add(line.drop(2).trim())
            }
            return all.filter { it.second.isNotEmpty() }.take(MOST).map { (version, lines) -> News(version, lines) }
        }
    }
}
