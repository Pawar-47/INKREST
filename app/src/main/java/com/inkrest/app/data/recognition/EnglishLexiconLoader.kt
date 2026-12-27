package com.inkrest.app.data.recognition

import android.content.Context

object EnglishLexiconLoader {
    fun load(context: Context): Set<String> =
        context.applicationContext.assets.open("nlp/english_lexicon.txt").bufferedReader().useLines { lines ->
            lines.filterNot { it.trimStart().startsWith("#") }
                .flatMap { line -> line.trim().split(Regex("\\s+")) }
                .filter { it.isNotEmpty() }
                .map { it.lowercase() }
                .toSet()
        }
}
