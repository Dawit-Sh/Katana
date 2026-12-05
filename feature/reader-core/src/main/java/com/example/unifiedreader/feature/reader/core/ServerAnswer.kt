package com.example.unifiedreader.feature.reader.core

/**
 * A book server's own words for why it couldn't send a book. It answered, so it isn't unreachable: Katana Desk says
 * the drive the book is on isn't connected, the file was moved, and so on. The reader shows these words instead of
 * "Something went wrong". (An IllegalStateException, as such answers were before, so nothing that catches them changes.)
 */
class ServerAnswer(message: String) : IllegalStateException(message)

/** The first [ServerAnswer] in this error or what caused it. */
fun Throwable.serverAnswer(): ServerAnswer? =
    generateSequence(this) { it.cause }.take(MAX_CAUSES).firstNotNullOfOrNull { it as? ServerAnswer }

private const val MAX_CAUSES = 8
