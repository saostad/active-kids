package com.activekids.game.motion

/** Split the song into calls and replies. Preserve the original backing track's beat
 * positions and keep a chord on one beat. Only the replies enter the judgement queue. */
internal class PianoEcho(chart: List<ScheduledPianoTile>, length: Int) {
    val calls = ArrayList<ScheduledPianoTile>()
    val responses = ArrayList<ScheduledPianoTile>()
    private class Phrase(val from: Long, val reply: Long, val beats: List<List<ScheduledPianoTile>>)
    private val phrases = ArrayList<Phrase>()

    init {
        if (length <= 0) responses.addAll(chart)
        else for (lap in chart.groupBy { it.lap }.values) {
            val beats = lap.groupBy { it.arriveMs }.values.toList()
            for (block in beats.chunked(length * 2)) {
                if (block.size < 2) {
                    responses.addAll(block.first())
                    continue
                }
                val count = block.size / 2
                val prompt = block.take(count)
                val first = block.first().first()
                val reply = block[count].first()
                val lastCall = prompt.last().first()
                val start = if (phrases.isEmpty()) 0L else {
                    val previous = responses.last().arriveMs
                    previous + (first.arriveMs - previous) / 2
                }
                phrases += Phrase(start, lastCall.arriveMs + (reply.arriveMs - lastCall.arriveMs) / 2, prompt)
                for (i in prompt.indices) {
                    val answer = block[count + i].first()
                    for (note in prompt[i]) {
                        calls += note
                        // Keep the input on the song grid. A sustained source note cannot
                        // extend into the next phrase or force a hold over a repeated key.
                        responses += note.copy(arriveMs = answer.arriveMs, fallMs = answer.fallMs, holdMs = 0L)
                    }
                }
                if (block.size % 2 == 1) responses.addAll(block.last())
            }
        }
    }

    private fun phrase(ms: Long): Phrase? {
        val index = phrases.binarySearchBy(ms) { it.from }
        return phrases.getOrNull(if (index >= 0) index else -index - 2)
    }
    fun listening(ms: Long) = phrase(ms)?.let { ms < it.reply } == true
    fun activeLane(ms: Long): Int? {
        val section = phrase(ms) ?: return null
        if (ms >= section.reply) return null
        return section.beats.lastOrNull { it.first().arriveMs <= ms }?.first()?.lane
    }
}
