package com.iqra.quran.data

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar

/**
 * What the user has practised, kept across process death.
 *
 * ## Two stores, on purpose
 *
 * - `practice.json` is the LIVE path. One row per recitation, written from the
 *   UI as the session runs. It is what makes a session count even if the engine
 *   never manages to write its own record.
 * - `aggregate.json` is the DURABLE path, and this is the part that matters.
 *
 * The engine writes a full record per session into `filesDir/sessions/`, and
 * **keeps only ten of them** - each is up to 4,000 frames, so ten is about 5 MB
 * and a hundred would be 52 MB. That is a sensible disk cap and a fatal one for
 * statistics: every record beyond the tenth is deleted, so a thirty-day streak
 * silently becomes an eleven-day one and a "most improved this month" figure
 * forgets the month.
 *
 * Retention of the raw evidence and retention of the statistic are different
 * questions, and coupling them loses data. So each session record is folded
 * once into an aggregate that is never pruned. It costs about 200 bytes a
 * session: a thousand sessions is 200 KB, which is not a thing worth deleting.
 *
 * The project's own history is why this is stated so loudly. `stall_gaps`
 * measured only gaps between moves, so a stall running to end-of-file scored as
 * "no stalls at all". `unjudgeableAyahs` counted frames and read 961. And every
 * session record on the device as of this writing carried **zero** word
 * verdicts, because `PracticeViewModel.loadSurah` clears the verdict map and a
 * surah handoff happens exactly when a session ends. An instrument that loses
 * its own data fails silently and looks like data.
 *
 * ## What is NOT stored
 *
 * The per-word verdicts as such. `aggregate.words` keeps only a count of how
 * often a word was wrong, which is what a "hardest words" list needs and is
 * small enough to keep forever. Yesterday's WRONG on a word is a judgement
 * about one attempt; rendering it as if it were current would be a lie.
 */
object PracticeLog {
    private const val LIVE = "practice.json"
    private const val AGG = "practice-aggregate.json"
    private const val SESSIONS = "sessions"
    private const val TAG = "PracticeLog"

    /** Live rows are capped; the aggregate is not. */
    const val MAX_RECORDS = 500

    // ---- the live row -----------------------------------------------------

    data class Session(
        val surah: Int,
        val ayahs: Int,
        val correct: Int,
        val wrong: Int,
        val skipped: Int,
        val unknown: Int,
        val wpm: Double,
        val millis: Long,
    ) {
        /**
         * Words the engine actually decided: a word came out and the model had
         * something to say about it.
         *
         * SKIPPED is deliberately NOT counted. It is the ABSENCE of a verdict -
         * "the evidence window did not cover this word" - and including it made
         * `judged` equal the surah's whole word count whenever a session produced
         * nothing else. The report then showed a large number under "words
         * judged" and a percentage derived from it, which reads as a score and is
         * in fact the population: with accuracy = correct / judged, a session that
         * tested nothing looked like a session that failed everything.
         */
        val judged: Int get() = correct + wrong

        /**
         * Share of judged words marked CORRECT, or null when nothing was judged.
         *
         * Null is not 0%. Reciting perfectly and being recorded without
         * resolving a single word both produce an empty numerator, and only one
         * of those is a failure.
         */
        val accuracy: Float?
            get() = if (judged <= 0) null else correct.toFloat() / judged

        fun toJson(): JSONObject = JSONObject().apply {
            put("s", surah); put("a", ayahs)
            put("c", correct); put("w", wrong); put("k", skipped); put("u", unknown)
            put("wpm", wpm); put("t", millis)
        }

        companion object {
            fun fromJson(o: JSONObject): Session? {
                val t = o.optLong("t", 0L)
                if (t <= 0L) return null
                return Session(
                    surah = o.optInt("s", 0), ayahs = o.optInt("a", 0),
                    correct = o.optInt("c", 0), wrong = o.optInt("w", 0),
                    skipped = o.optInt("k", 0), unknown = o.optInt("u", 0),
                    wpm = o.optDouble("wpm", 0.0), millis = t,
                )
            }
        }
    }

    // ---- one engine session record, folded --------------------------------

    /**
     * The parts of a `filesDir/sessions/<record>.json` record worth keeping forever.
     *
     * Every field is read with `opt`, because the records outlive their schema:
     * records written before `ayahStatus` existed have no such key at all, and
     * a parser that assumes the field is present throws on the user's own
     * history rather than skipping one old row.
     */
    data class Record(
        val name: String,
        /**
         * Record schema version. v2 writes `wu` as a true fraction of the
         * word's own units (first unit 0, last 1000); v1's normalisation made
         * the value binary, so a v1 `wu` of 1000 means only "past the first
         * unit" - readers that care must branch here rather than trust the
         * number. Absent from the oldest records, which are v1 by definition.
         */
        val v: Int = 1,
        val flushedAt: Long,
        val startedAt: Long,
        val lockAyah: Int,
        val ended: Boolean,
        val reason: String,
        val wpm: Double,
        val moves: Int,
        val reversals: Int,
        val evaluations: Int,
        val unjudgeable: Int,
        val frames: Int,
        /**
         * Words abandoned because the lock had visited their ayah but the audio
         * window was empty - an index pointing at nothing. Zero normally.
         *
         * Non-zero is not a judgement-quality problem, it is the engine failing to
         * see anything, and it is invisible on screen because every such word
         * renders as UNKNOWN: muted, no highlight, indistinguishable from a word
         * the reciter has not reached yet. That is why it is carried explicitly.
         * Absent from records written before it existed, so 0 then.
         */
        val noWindowWords: Int = 0,
        /** How many times that happened, so a repeated trigger is distinguishable. */
        val emptyWindows: Int = 0,
        val correct: Int,
        val wrong: Int,
        val skipped: Int,
        val unknown: Int,
        /**
         * The engine's own verdict total, from `counters.judgedWords`.
         *
         * Preferred over reconstructing one from [ayahStatus] wherever it is
         * present, because it is the number the engine states about itself. Zero
         * on records written before it existed, which is why [judged] still has to
         * work without it.
         */
        val judgedWords: Int,
        /** Surah the session STARTED in. See [surahNow] before pairing with [lockAyah]. */
        val surahStart: Int,
        /** Surah the lock is in at flush time. Equal to [surahStart] unless handed off. */
        val surahNow: Int,
        /** surah -> [correct, wrong, skipped, unknown], accumulated across that surah. */
        val perSurah: Map<Int, IntArray>,
        /**
         * "surah:ayah" -> [correct, wrong, skipped, unknown, words].
         *
         * The fifth slot is the ayah's OWN word count from the mushaf, carried so a
         * record knows what it was a fraction OF. Without it every report could say
         * "23 words decided" and not whether that was a good session or a bad one:
         * 23 of a 29-word surah is nearly perfect and 23 of a 600-word surah is
         * barely started. Records written before this slot existed carry four, which
         * is why every reader of it must use `getOrNull(4)`.
         */
        val perAyah: Map<String, IntArray>,
        /** The "surah:ayah:word" keys that ended WRONG, in the record's order. */
        val missed: List<String>,
        /**
         * The session's own audio, when the record names it (build 260 on): a
         * WAV beside the record in filesDir/sessions/. `audioStartMs` is the
         * wall time of the WAV's FIRST sample on the record's clock, so a
         * verdict at `wt` is heard at `wt - (audioStartMs - startedAt)` into
         * the file; `audioSamples` at 16 kHz gives the duration. Null/0 on
         * older records - no audio was kept, and readers must say that rather
         * than show a silent player.
         */
        val audioFile: String? = null,
        val audioStartMs: Long = 0L,
        val audioSamples: Long = 0L,
        /**
         * The retained phoneme stream and, on the same clock as [WordRow.wt],
         * when each symbol arrived. Present on records since the emission
         * capture; empty on older ones. This is what lets the report say WHAT
         * the model heard around a verdict - the record's own words array
         * never carries it.
         */
        val emissions: List<String> = emptyList(),
        /** Which model heard them; see `VoiceModel`. Empty before models had names. */
        val model: String = "",
        val emMs: List<Long> = emptyList(),
        /** Engine advisories from this session - things the engine noticed but would not decide. */
        val advisories: List<AdvisoryNote> = emptyList(),
        /** Every word row in written order, including SKIPPED/UNKNOWN (the population, not the score). */
        val wordRows: List<WordRow> = emptyList(),
        val frameRows: List<FramePoint> = emptyList(),
        /**
         * Letters of the session's CORRECT words, counted at write time from
         * the mushaf text. Silent data: the report shows it as a plain figure
         * and the practice stats accumulate it - there is no reward display
         * anywhere. Null on records written before the field existed.
         */
        val letters: Long? = null,
        /** Ayat fully decided - every mushaf word of the ayah carries a verdict. */
        val ayatDone: Int? = null,
    ) {

    data class AdvisoryNote(val key: String, val kind: String, val count: Int)

    /**
     * One word row as the record wrote it: the verdict, and - for WRONG and
     * any session with the capture - where the blame sat (`wu`, 0..1000 into
     * the word's own units) and when the verdict was decided (`wt`, ms since
     * the session started). This is the ordered walk-through the report needs:
     * without it the record could say HOW MANY words were decided, never
     * WHICH word was decided when, and idea A ("a list of the recited words
     * against the actual words") could not exist on device.
     *
     * `wu` only carries its full meaning on v2 records (first unit 0, last
     * 1000, fractions between); on v1 it was binary, and 1000 means only
     * "past the first unit". See [Record.v].
     *
     * WRONG rows on records from builds with the kind split also carry what
     * KIND of mismatch charged the word: `wsub` units answered with a
     * different sound, `wmiss` answered with nothing, of `wunits` own units.
     * Optional like `wu`; a row without them simply predates the split.
     *
     * A CORRECT row that was earlier WRONG also carries `wa`: the moment the
     * acquittal turned it green. `wt` stays the accusation's own time, which
     * the WAV/replay anchors to; the report orders and dates the green row by
     * `wa`, or it would print a green word at the instant it was red.
     */
    data class WordRow(
        val key: String, val st: String, val wu: Int? = null, val wt: Int? = null,
        val wa: Int? = null,
        val wsub: Int? = null, val wmiss: Int? = null, val wunits: Int? = null,
        /** What was heard of it and the right form it was weighed against, in plain
         *  sounds, when a second listener was asked about the word. */
        val heard: String? = null, val right: String? = null,
    )

    /**
     * One poll row of the record's frame ring, as written. The console's
     * night replays the lock walk from these, and its silence mist from the
     * stretches where nothing was decided (tag != DECIDED) or no frame exists
     * at all. tag: 0 decided, 1 empty window, 2 handoff, 3 sibling escape.
     */
    data class FramePoint(
        val tMs: Long, val lock: Int, val tag: Int,
        /** "s" on the record's frame row; 0 on records written before it. */
        val surah: Int = 0,
    )
        /**
         * Every word the engine recorded a status for, including SKIPPED and
         * UNKNOWN - which are the ABSENCE of a verdict, not one. This is the
         * population, not the score. `judgedWords` is the score.
         */
        /**
         * Every word the engine recorded a status for, including SKIPPED and
         * UNKNOWN - which are the ABSENCE of a verdict, not one. This is the
         * population, not the score.
         *
         * It used to fall back to the CORRECT+WRONG sum whenever the engine had
         * written a `judgedWords` count, so the same field meant two different
         * things depending on record age. A record always describes its words, so
         * the population is always derivable.
         */
        val recorded: Int get() = correct + wrong + skipped + unknown

        /**
         * Words the engine actually judged: a word came out, and the model said
         * whether it matched.
         *
         * This is the denominator accuracy uses, and the change is not cosmetic.
         * Three sessions on a device with no one reciting produced 140 SKIPPED and
         * 10 UNKNOWN and not one judged word - the lock timed out and walked past
         * everything. With SKIPPED in the denominator that reads as "0.0%", which
         * is not a bad result, it is a fabricated one: there was no result. A
         * figure nobody attempted must leave the ratio undefined, and this file's
         * own header has said since before any of this existed that "no data yet"
         * and "zero percent" are different claims.
         */
        val judged: Int get() = correct + wrong

        val accuracy: Float? get() = if (judged <= 0) null else correct.toFloat() / judged

        /**
         * Accuracy counting words the model never produced a phoneme for.
         *
         * [accuracy] deliberately excludes UNKNOWN, because a word the engine could
         * not hear is a fact about the engine and must not count against the
         * reciter. That makes the headline flattering when a lot went unheard, so
         * this is shown next to it rather than instead of it.
         */
        val accuracyWithUnknown: Float?
            get() {
                val total = correct + wrong + unknown
                return if (total <= 0) null else correct.toFloat() / total
            }

        /** The lock passed these without judging. Not a mistake and not an attempt. */
        val skippedOver: Int get() = skipped

        /**
         * Session length in seconds, or null when it cannot be believed.
         *
         * `flushedAt - startedAt` is the only duration a record carries, and it is
         * wrong more often than it is right: a placeholder record has startedAt 0,
         * which reads as fifty-six years, and a file that was flushed again after
         * the app was reopened counts the gap as recitation time. So a missing
         * start, a non-positive length, or anything past four hours is reported as
         * unknown rather than as a number - a person is not going to sit in one
         * place reciting for four hours, so a larger figure is a stale file, not a
         * session.
         */
        val durationSec: Int?
            get() {
                if (startedAt <= 0L || flushedAt <= startedAt) return null
                val secs = (flushedAt - startedAt) / 1000L
                return if (secs in 1..14400) secs.toInt() else null
            }

        val dayKey: Long get() = dayKeyOf(startedAt)

        /**
         * The surah:ayah pair to show a human, or null when there isn't one.
         *
         * A surah handoff calls loadSurah(surah + 1) and moves the lock into the
         * new surah, so `surahStart` and `lockNow` end up describing DIFFERENT
         * surahs and the naive pair "2:255" is a position that does not exist.
         */
        val safePosition: Pair<Int, Int>?
            get() = if (surahStart > 0 && surahStart == surahNow && lockAyah > 0)
                surahStart to lockAyah else null
    }

    // ---- derived ----------------------------------------------------------

    data class SurahProgress(
        val surah: Int,
        val sessions: Int,
        /** Distinct ayat reached in this surah. Never a count of sessions. */
        val reached: Int,
        /** The surah's own length, for the coverage term in [mastery]. */
        val ayahCount: Int,
        val correct: Int,
        val wrong: Int,
        val skipped: Int,
        val unknown: Int,
        val lastPractised: Long,
    ) {
        /**
         * Words the engine actually decided: a word came out and the model had
         * something to say about it.
         *
         * SKIPPED is deliberately NOT counted. It is the ABSENCE of a verdict -
         * "the evidence window did not cover this word" - and including it made
         * `judged` equal the surah's whole word count whenever a session produced
         * nothing else. The report then showed a large number under "words
         * judged" and a percentage derived from it, which reads as a score and is
         * in fact the population: with accuracy = correct / judged, a session that
         * tested nothing looked like a session that failed everything.
         */
        val judged: Int get() = correct + wrong
        val accuracy: Float? get() = if (judged <= 0) null else correct.toFloat() / judged

        /**
         * 0..1 for a progress bar, and deliberately not [accuracy].
         *
         * One perfect surah is not a mastered surah, so accuracy is weighted by
         * how much of the surah has actually been recited through. Logarithmic, so
         * the bar keeps moving after the first few sessions instead of pinning at
         * full immediately.
         *
         * [ayahCount] is the surah's real length and [reached] is how far the lock
         * got, so the volume term is "how much of it you covered". The previous
         * version used [ayahs], which for live rows is the highest ayah NUMBER
         * reached - so someone reciting 2:255 twenty times was shown a bar driven
         * by the number 255.
         */
        val mastery: Float
            get() {
                val a = accuracy ?: 0f
                val whole = if (ayahCount > 0) minOf(reached, ayahCount) else reached
                val volume = (kotlin.math.ln(1f + whole.toFloat()) / kotlin.math.ln(1f + 61f))
                    .coerceIn(0f, 1f)
                return (a * volume).coerceIn(0f, 1f)
            }
    }

    /** A word you keep getting wrong, with enough context to act on it. */
    data class HardWord(
        val key: String,
        /** Sessions that ended with it wrong. A word merely not heard is not a miss. */
        val misses: Int,
        val lastAt: Long,
        /** Sessions since the last miss that ended with it right. */
        val cleanSince: Int = 0,
    ) {
        val surah: Int get() = key.substringBefore(':').toIntOrNull() ?: 0
        val ayah: Int get() = key.split(":").getOrNull(1)?.toIntOrNull() ?: 0
        val wordInAyah: Int get() = key.split(":").getOrNull(2)?.toIntOrNull() ?: 0
    }

    /**
     * One point on the practice timeline. Every trend, sparkline and comparison in
     * the report is drawn from a list of these, oldest first.
     */
    data class SessionPoint(
        val dayKey: Long,
        val accuracy: Float?,
        val wpm: Double,
        val judged: Int,
        val wrong: Int,
        val durationSec: Int,
        val surah: Int,
        val ayat: Int,
        val name: String,
    )

    data class Summary(
        val sessions: Int,
        val judgedWords: Int,
        /** Letters of CORRECT words, summed over records that carry the count. */
        val letters: Long?,
        /** Ayat fully decided, summed over records that carry the count. */
        val ayatDone: Long?,
        /** Total recitation seconds across all ingested sessions. */
        val totalTimeSec: Long,
        /** Distinct ayat reached. Was previously a sum of distinct-surah counts. */
        val ayahs: Int,
        val accuracy: Float?,
        /** Accuracy counting words the engine never heard. See [Record.accuracyWithUnknown]. */
        val accuracyWithUnknown: Float?,
        val currentStreak: Int,
        val longestStreak: Int,
        val surahs: List<SurahProgress>,
        val days: List<Long>,
        val recent: List<Record>,
        val hardest: List<HardWord>,
        val recordsIngested: Int,
        /** Oldest first. The x-axis of every trend chart. */
        val series: List<SessionPoint>,
    ) {
        val activeDays: Int get() = days.size
        val isEmpty: Boolean get() = sessions == 0
    }

    // ---- the durable aggregate -------------------------------------------

    /**
     * The history: one [SessionShare] per record, by file name.
     *
     * [earlier] is what a version 1 file had added up for sessions it no longer
     * knew by name. It cannot be taken apart, only kept.
     */
    private class Agg {
        val shares = LinkedHashMap<String, SessionShare>()
        var earlier = Earlier()
    }

    private class Earlier(
        val sessions: Int = 0,
        val correct: Long = 0L,
        val wrong: Long = 0L,
        val skipped: Long = 0L,
        val unknown: Long = 0L,
        val ayat: Long = 0L,
        /** surah -> correct, wrong, skipped, unknown, sessions. */
        val surahs: Map<Int, IntArray> = emptyMap(),
        val days: List<Long> = emptyList(),
    )

    // ---- live path (unchanged behaviour, kept on purpose) ----------------

    private fun liveFile(ctx: Context) = File(ctx.filesDir, LIVE)

    fun load(ctx: Context): List<Session> {
        val f = liveFile(ctx)
        if (!f.isFile) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let(Session::fromJson)
            }.sortedByDescending { it.millis }
        } catch (e: Exception) {
            // A corrupt log must never stop the app opening. Losing history is
            // recoverable; refusing to launch because of it is not.
            Log.w(TAG, "practice log unreadable, starting empty", e)
            emptyList()
        }
    }

    fun append(ctx: Context, s: Session) {
        val existing = load(ctx).toMutableList()
        val today = dayKeyOf(s.millis)
        // Same surah, same day: merge rather than stack. Without this, five
        // retries of one difficult ayah render as five sessions and a
        // five-session streak on one afternoon - the exact lie a streak is
        // supposed to be immune to.
        val i = existing.indexOfFirst { it.surah == s.surah && dayKeyOf(it.millis) == today }
        if (i >= 0) {
            val old = existing[i]
            existing[i] = old.copy(
                ayahs = maxOf(old.ayahs, s.ayahs),
                correct = old.correct + s.correct,
                wrong = old.wrong + s.wrong,
                skipped = old.skipped + s.skipped,
                unknown = old.unknown + s.unknown,
                wpm = if (s.wpm > 0) s.wpm else old.wpm,
                millis = maxOf(old.millis, s.millis),
            )
        } else {
            existing.add(0, s)
        }
        existing.sortByDescending { it.millis }
        writeJson(liveFile(ctx), JSONArray().also { arr ->
            existing.take(MAX_RECORDS).forEach { arr.put(it.toJson()) }
        })
    }

    fun clear(ctx: Context) {
        // The raw records too. Clearing only the two aggregate files left
        // filesDir/sessions/*.json in place, and the next `summarise` -> `ingest`
        // folded them straight back in - so "Clear practice history" appeared to
        // work and the history returned on the very next screen. A button that
        // lies about destroying something is worse than no button.
        runCatching { liveFile(ctx).delete() }
        runCatching {
            File(ctx.filesDir, AGG).delete()
            File(ctx.filesDir, "$AGG.tmp").delete()
        }
        runCatching {
            File(ctx.filesDir, SESSIONS).listFiles()?.forEach { it.delete() }
        }
    }

    private fun writeJson(dest: File, payload: JSONArray) {
        try {
            val tmp = File(dest.parentFile, dest.name + ".tmp")
            tmp.writeText(payload.toString())
            // Rename is atomic within a directory, so a kill mid-write leaves
            // the previous file whole rather than a truncated one.
            if (!tmp.renameTo(dest)) {
                dest.writeText(payload.toString())
                tmp.delete()
            }
        } catch (e: Exception) {
            Log.w(TAG, "could not write $dest", e)
        }
    }

    // ---- ingest the engine's own records ---------------------------------

    /**
     * Fold any session record we have not folded yet into the aggregate.
     *
     * Idempotent, and keyed on (name, flushedAt) rather than name alone: the
     * engine re-writes a record on a timer while the session runs, so the same
     * file legitimately changes underneath us and a name-only check would keep
     * the first, emptiest version for ever.
     *
     * Returns how many records were newly folded. Cheap enough to call whenever
     * the practice surface appears.
     */
    fun ingest(ctx: Context): Int {
        val dir = File(ctx.filesDir, SESSIONS)
        val files = dir.listFiles { _, n -> n.endsWith(".json") } ?: return 0
        if (files.isEmpty()) return 0
        val agg = loadAgg(ctx)
        var added = 0
        // Oldest first, so a partial fold is still a prefix rather than a hole.
        files.sortedBy { it.name }.forEach { f ->
            val flushed = f.lastModified()
            val have = agg.shares[f.name]
            // Re-fold a share that predates the per-ayah counts: the record is
            // still on the phone, so its counts can still be read once. A
            // share whose record was pruned stays as it is - unverifiable,
            // never guessed.
            if (have != null && have.flushedAt >= flushed && have.perAyah != null) return@forEach
            val r = try { parseRecord(f.name, f.readText()) } catch (e: Exception) {
                Log.w(TAG, "unreadable session record ${f.name}", e); null
            }
            if (r == null) return@forEach

            // The engine rewrites a record every ~25 s, so the same name comes
            // back with more in it. Its share is replaced whole.
            agg.shares.remove(f.name)
            val missedBefore = HashSet<String>()
            agg.shares.values.forEach { missedBefore.addAll(it.missed) }
            agg.shares[f.name] = shareOf(r, flushed, missedBefore)
            added++
        }
        if (added > 0) saveAgg(ctx, agg)
        return added
    }

    /** Tolerant parse: every field optional, because the schema has moved on. */
    /** What [r] adds to the history. [missedBefore] are words any session missed. */
    private fun shareOf(r: Record, flushedAt: Long, missedBefore: Set<String>): SessionShare {
        val ayatOf = HashMap<Int, MutableList<Int>>()
        r.perAyah.keys.forEach { k ->
            val surah = k.substringBefore(':').toIntOrNull() ?: return@forEach
            val ayah = k.substringAfter(':').toIntOrNull() ?: return@forEach
            ayatOf.getOrPut(surah) { ArrayList() }.add(ayah)
        }
        return SessionShare(
            flushedAt = flushedAt,
            startedAt = r.startedAt,
            dayKey = r.dayKey,
            correct = r.correct, wrong = r.wrong, skipped = r.skipped, unknown = r.unknown,
            ayat = r.perAyah.size,
            letters = r.letters ?: 0L,
            ayatDone = r.ayatDone ?: 0,
            wpm = r.wpm,
            durationSec = r.durationSec ?: 0,
            surah = r.surahStart,
            surahs = r.perSurah.mapValues { (_, v) -> v.copyOf(4) },
            reached = ayatOf.mapValues { (_, v) -> PracticeShares.runs(v) },
            missed = r.missed,
            recovered = r.wordRows
                .filter { it.st == "CORRECT" && it.key in missedBefore }.map { it.key },
            // Four slots, like surahs: the record's fifth (the ayah's own word
            // count) is the session's denominator, not the share's business.
            perAyah = r.perAyah.mapValues { (_, v) -> v.copyOf(4) },
        )
    }

    private fun parseRecord(name: String, body: String): Record? {
        val o = JSONObject(body)
        val c = o.optJSONObject("counters") ?: JSONObject()
        val per = HashMap<Int, IntArray>()
        // "surah:ayah" -> counts. Kept at ayah resolution because that is the unit
        // a report is read over: a strip of ayat, which ayat is slow, which surah
        // is weak. Collapsing to four session totals throws away the only part of
        // this that a person can act on.
        val perAyah = LinkedHashMap<String, IntArray>()
        var correct = 0; var wrong = 0; var skipped = 0; var unknown = 0
        val ah = o.optJSONArray("ayahStatus")
        if (ah != null) {
            for (i in 0 until ah.length()) {
                val a = ah.optJSONObject(i) ?: continue
                val key = a.optString("ayah")
                val sn = key.substringBefore(':').toIntOrNull() ?: continue
                val an = key.substringAfter(':', "").toIntOrNull() ?: continue
                val v = per.getOrPut(sn) { IntArray(4) }
                val cc = a.optInt("correct", 0); val ww = a.optInt("wrong", 0)
                val ss = a.optInt("skipped", 0); val uu = a.optInt("unknown", 0)
                v[0] += cc; v[1] += ww; v[2] += ss; v[3] += uu
                val pa = perAyah.getOrPut("$sn:$an") { IntArray(5) }
                pa[0] += cc; pa[1] += ww; pa[2] += ss; pa[3] += uu
                // The engine's own count for the ayah, when it states one. It is the
                // only figure here that is not a sum of verdicts, and it is what the
                // report's denominator must be.
                val total = a.optInt("words", 0)
                if (total > pa[4]) pa[4] = total
                correct += cc; wrong += ww; skipped += ss; unknown += uu
            }
        }
        // Every row is kept, and what counts as a miss is read off the status.
        //
        // This has been wrong in both directions. The writer once sent only
        // WRONG and UNKNOWN rows; when it began to send them all, a flawless
        // recitation produced a list of "hardest words" headed by the ones said
        // right. Then UNKNOWN counted as half a miss, so words the engine had not
        // heard were listed, in red, as words that slipped. Only WRONG is a miss.
        val rows = ArrayList<Record.WordRow>()
        val ws = o.optJSONArray("words")
        if (ws != null) {
            for (i in 0 until ws.length()) {
                val w = ws.optJSONObject(i) ?: continue
                val k = w.optString("key")
                if (k.isEmpty()) continue
                val st = w.optString("st")
                // Every row is kept, whatever its status - the population the
                // report's log walks through. wu/wt are optional by design:
                // records written before the capture carry neither, and a
                // word that never went through the WRONG path carries no wu.
                rows.add(
                    Record.WordRow(
                        key = k,
                        st = st.ifEmpty { "UNKNOWN" },
                        wu = if (w.has("wu")) w.optInt("wu") else null,
                        wt = if (w.has("wt")) w.optInt("wt") else null,
                        wa = if (w.has("wa")) w.optInt("wa") else null,
                        wsub = if (w.has("wsub")) w.optInt("wsub") else null,
                        wmiss = if (w.has("wmiss")) w.optInt("wmiss") else null,
                        wunits = if (w.has("wunits")) w.optInt("wunits") else null,
                        heard = if (w.has("hd")) w.optString("hd") else null,
                        right = if (w.has("rt")) w.optString("rt") else null,
                    )
                )
            }
        }
        return Record(
            name = name,
            v = o.optInt("v", 1),
            flushedAt = o.optLong("flushedAt", 0L),
            startedAt = o.optLong("startedAt", 0L),
            surahStart = o.optInt("surahStart", 0),
            surahNow = o.optInt("surahNow", o.optInt("surahStart", 0)),
            lockAyah = o.optInt("lockNow", 0),
            ended = o.optBoolean("ended", false),
            reason = o.optString("reason", ""),
            wpm = o.optDouble("wpmEma", 0.0),
            moves = c.optInt("moves", 0),
            reversals = c.optInt("reversals", 0),
            evaluations = c.optInt("evaluations", 0),
            unjudgeable = c.optInt("unjudgeableAyahs", 0),
            noWindowWords = c.optInt("noWindowWords", 0),
            emptyWindows = c.optInt("emptyWindows", 0),
            frames = o.optJSONArray("frames")?.length() ?: 0,
            correct = correct, wrong = wrong, skipped = skipped, unknown = unknown,
            judgedWords = c.optInt("judgedWords", 0),
            perSurah = per, perAyah = perAyah,
            missed = rows.filter { it.st == "WRONG" }.map { it.key },
            audioFile = o.optString("audioFile", "").ifEmpty { null },
            audioStartMs = o.optLong("audioStartMs", 0L),
            audioSamples = o.optLong("audioSamples", 0L),
            model = o.optString("model"),
            emissions = run {
                val arr = o.optJSONArray("emissions") ?: org.json.JSONArray()
                List(arr.length()) { i -> arr.optString(i) }
            },
            emMs = run {
                val arr = o.optJSONArray("emMs") ?: org.json.JSONArray()
                List(arr.length()) { i -> arr.optLong(i) }
            },
            letters = (o.optJSONObject("counters")?.optLong("letters")
                ?: if (o.has("letters")) o.optLong("letters") else null),
            ayatDone = if (o.has("ayatDone")) o.optInt("ayatDone") else null,
            wordRows = rows,
            frameRows = run {
                val arr = o.optJSONArray("frames") ?: org.json.JSONArray()
                List(arr.length()) { i ->
                    val fr = arr.optJSONObject(i) ?: return@List Record.FramePoint(0L, 0, 0)
                    Record.FramePoint(fr.optLong("t"), fr.optInt("lock"),
                        fr.optInt("tag"), fr.optInt("s"))
                }
            },
            advisories = run {
                val arr = o.optJSONArray("advisories") ?: org.json.JSONArray()
                List(arr.length()) { i ->
                    val a = arr.getJSONObject(i)
                    Record.AdvisoryNote(a.optString("key"), a.optString("kind"), a.optInt("count"))
                }
            },
        )
    }

    private fun loadAgg(ctx: Context): Agg {
        val f = File(ctx.filesDir, AGG)
        if (!f.isFile) return Agg()
        return try {
            val o = JSONObject(f.readText())
            if (o.optInt("v", 1) < 2) fromVersion1(o) else Agg().also { a ->
                o.optJSONObject("shares")?.let { so ->
                    so.keys().asSequence().sorted().forEach { name ->
                        so.optJSONObject(name)?.let { a.shares[name] = shareFrom(it) }
                    }
                }
                o.optJSONObject("earlier")?.let { e ->
                    a.earlier = Earlier(
                        sessions = e.optInt("n"),
                        correct = e.optLong("c"), wrong = e.optLong("w"),
                        skipped = e.optLong("k"), unknown = e.optLong("u"),
                        ayat = e.optLong("a"),
                        surahs = intsByKey(e.optJSONObject("surahs")),
                        days = longs(e.optJSONArray("days")),
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "aggregate unreadable, rebuilding from records", e)
            Agg()
        }
    }

    private fun shareFrom(o: JSONObject): SessionShare {
        val c = longs(o.optJSONArray("c"))
        fun at(i: Int) = c.getOrElse(i) { 0L }
        return SessionShare(
            flushedAt = o.optLong("f"),
            startedAt = o.optLong("t"),
            dayKey = o.optLong("d"),
            correct = at(0).toInt(), wrong = at(1).toInt(),
            skipped = at(2).toInt(), unknown = at(3).toInt(),
            ayat = at(4).toInt(), letters = at(5), ayatDone = at(6).toInt(),
            wpm = at(7) / 10.0, durationSec = at(8).toInt(), surah = at(9).toInt(),
            surahs = intsByKey(o.optJSONObject("s")).mapValues { (_, v) -> v.copyOf(4) },
            reached = intsByKey(o.optJSONObject("r")),
            missed = strings(o.optJSONArray("m")),
            recovered = strings(o.optJSONArray("g")),
            // Absent is null - the share predates the field and must stay
            // unverifiable; an empty object is an empty map and is known.
            perAyah = o.optJSONObject("p")?.let { intsByAyahKey(it) },
        )
    }

    /** "surah:ayah" -> counts, as [saveAgg] writes them. */
    private fun intsByAyahKey(o: JSONObject): Map<String, IntArray> {
        val out = HashMap<String, IntArray>()
        o.keys().forEach { k ->
            val a = o.optJSONArray(k) ?: return@forEach
            out[k] = IntArray(a.length()) { a.optInt(it) }
        }
        return out
    }

    /**
     * A version 1 file: running totals, with some of what each session added.
     *
     * What it can say per session becomes that session's share. Its misses can be
     * told apart exactly: a session listed a word once, with weight 2 for WRONG
     * and 1 for UNKNOWN, and only the first was ever a mistake. Whatever the
     * totals hold beyond those sessions is kept as [Earlier]: a history that
     * shrinks on an update reads as a loss, and would be one.
     *
     * Records still on the phone are read again, because version 1 did not keep
     * which ayat they reached: their shares are marked as never read.
     */
    private fun fromVersion1(o: JSONObject): Agg {
        val a = Agg()
        val folded = o.optJSONObject("folded") ?: JSONObject()
        val hard = o.optJSONObject("foldedHard") ?: JSONObject()
        val surahs = o.optJSONObject("foldedSurahs") ?: JSONObject()
        val series = o.optJSONObject("series") ?: JSONObject()
        folded.keys().asSequence().sorted().forEach { name ->
            // A bare timestamp has no figures of its own; they are in the totals.
            val v = folded.optJSONArray(name)?.let { longs(it) } ?: return@forEach
            val p = longs(series.optJSONArray(name))
            a.shares[name] = SessionShare(
                flushedAt = 0L,
                // "s-<started>-<surah>-#<build>.json"
                startedAt = name.split("-").getOrNull(1)?.toLongOrNull() ?: 0L,
                dayKey = p.getOrElse(0) { 0L },
                correct = v.getOrElse(1) { 0L }.toInt(), wrong = v.getOrElse(2) { 0L }.toInt(),
                skipped = v.getOrElse(3) { 0L }.toInt(), unknown = v.getOrElse(4) { 0L }.toInt(),
                ayat = v.getOrElse(5) { 0L }.toInt(),
                letters = 0L, ayatDone = 0,
                wpm = p.getOrElse(2) { 0L } / 10.0,
                durationSec = p.getOrElse(5) { 0L }.toInt(),
                surah = p.getOrElse(6) { 0L }.toInt(),
                surahs = intsByKey(surahs.optJSONObject(name)).mapValues { (_, x) -> x.copyOf(4) },
                reached = emptyMap(),
                missed = hard.optJSONObject(name)?.let { h ->
                    h.keys().asSequence().filter { h.optLong(it) >= 2L }.toList()
                }.orEmpty(),
                recovered = emptyList(),
            )
        }
        val known = a.shares.values
        val bySurah = PracticeShares.bySurah(known)
        val sessionsOf = HashMap<Int, Int>()
        known.forEach { sh -> sh.surahs.keys.forEach { sessionsOf[it] = (sessionsOf[it] ?: 0) + 1 } }
        val days = known.map { it.dayKey }.toHashSet()
        fun rest(total: Long, part: Long) = (total - part).coerceAtLeast(0L)
        a.earlier = Earlier(
            sessions = rest(o.optLong("n"), known.size.toLong()).toInt(),
            correct = rest(o.optLong("c"), known.sumOf { it.correct.toLong() }),
            wrong = rest(o.optLong("w"), known.sumOf { it.wrong.toLong() }),
            skipped = rest(o.optLong("k"), known.sumOf { it.skipped.toLong() }),
            unknown = rest(o.optLong("u"), known.sumOf { it.unknown.toLong() }),
            ayat = rest(o.optLong("a"), known.sumOf { it.ayat.toLong() }),
            surahs = intsByKey(o.optJSONObject("surahs")).mapValues { (n, v) ->
                val part = bySurah[n]
                IntArray(5) { i ->
                    val mine = if (i == 4) sessionsOf[n] ?: 0 else part?.get(i) ?: 0
                    (v.getOrElse(i) { 0 } - mine).coerceAtLeast(0)
                }
            }.filterValues { it.any { x -> x > 0 } },
            days = longs(o.optJSONArray("days")).filter { it > 0L && it !in days },
        )
        return a
    }

    private fun longs(a: JSONArray?): List<Long> =
        if (a == null) emptyList() else List(a.length()) { a.optLong(it) }

    private fun strings(a: JSONArray?): List<String> =
        if (a == null) emptyList() else List(a.length()) { a.optString(it) }

    private fun intsByKey(o: JSONObject?): Map<Int, IntArray> {
        val out = HashMap<Int, IntArray>()
        o?.keys()?.forEach { k ->
            val a = o.optJSONArray(k) ?: return@forEach
            out[k.toIntOrNull() ?: return@forEach] = IntArray(a.length()) { a.optInt(it) }
        }
        return out
    }

    private fun byKey(m: Map<Int, IntArray>) = JSONObject().apply {
        m.forEach { (k, v) -> put("$k", JSONArray(v.toList())) }
    }

    private fun saveAgg(ctx: Context, a: Agg) {
        try {
            val o = JSONObject()
            o.put("v", 2)
            o.put("shares", JSONObject().apply {
                a.shares.forEach { (name, s) ->
                    put(name, JSONObject().apply {
                        put("f", s.flushedAt); put("t", s.startedAt); put("d", s.dayKey)
                        put("c", JSONArray(listOf(
                            s.correct, s.wrong, s.skipped, s.unknown, s.ayat, s.letters,
                            s.ayatDone, (s.wpm * 10).toLong(), s.durationSec, s.surah,
                        )))
                        put("s", byKey(s.surahs)); put("r", byKey(s.reached))
                        put("m", JSONArray(s.missed)); put("g", JSONArray(s.recovered))
                        // Only when the fold knew the counts: a null written
                        // as an empty object would read as "known empty" and
                        // stop [ingest] from ever re-folding the record that
                        // could repair it.
                        s.perAyah?.let { pa ->
                            put("p", JSONObject().apply {
                                pa.forEach { (k, v) -> put(k, JSONArray(v.toList())) }
                            })
                        }
                    })
                }
            })
            val e = a.earlier
            o.put("earlier", JSONObject().apply {
                put("n", e.sessions); put("c", e.correct); put("w", e.wrong)
                put("k", e.skipped); put("u", e.unknown); put("a", e.ayat)
                put("surahs", byKey(e.surahs)); put("days", JSONArray(e.days))
            })
            val dest = File(ctx.filesDir, AGG)
            val tmp = File(ctx.filesDir, AGG + ".tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(dest)) { dest.writeText(o.toString()); tmp.delete() }
        } catch (e: Exception) {
            Log.w(TAG, "could not write aggregate", e)
        }
    }

    // ---- read ------------------------------------------------------------

    /**
     * Name of the session record most recently written to disk, or null if none.
     *
     * Exists so a finished recitation can jump straight to its own report. The
     * engine flushes the final record synchronously inside `stopRecite`, before it
     * tears the session down, so by the time the UI reacts to the stop the file is
     * already there - and reading for the newest file is reliable without needing a
     * handoff from the view model.
     *
     * By last-modified rather than by name: the engine names records by start time
     * and rewrites them on a timer during the session, so a name sort can put an
     * older, still-being-rewritten record last.
     */
    fun latestRecordName(ctx: Context): String? = try {
        File(ctx.filesDir, SESSIONS)
            .listFiles { _, n -> n.endsWith(".json") }
            ?.maxByOrNull { it.lastModified() }
            ?.name
    } catch (e: Exception) {
        Log.w(TAG, "could not list session records", e); null
    }

    private fun recordByName(ctx: Context, name: String): Record? = try {
        val f = File(File(ctx.filesDir, SESSIONS), name)
        if (f.isFile) parseRecord(name, f.readText()) else null
    } catch (e: Exception) { null }

    /**
     * Delete one session: its record, the audio that belongs to it, and its share
     * of the history - and nothing else.
     *
     * This used to drop the whole aggregate and let the next [summarise] rebuild
     * it from the records left on the phone. Only the newest are kept there, so
     * deleting one session deleted every older one from the totals, the streak
     * and the words to work on. Returns false when nothing was deleted, so the
     * caller can say so rather than claim a success it did not have.
     */
    fun deleteSession(ctx: Context, name: String): Boolean {
        val dir = File(ctx.filesDir, SESSIONS)
        val f = File(dir, name)
        val stem = name.removeSuffix(".json")
        val audio = File(dir, "$stem.wav")
        val tmp = File(dir, "$name.tmp")
        val had = f.isFile
        val ok = runCatching {
            // Read before the record goes: a session never folded has no share.
            ingest(ctx)
            if (f.isFile) f.delete()
            if (audio.isFile) audio.delete()
            if (tmp.isFile) tmp.delete()
            val agg = loadAgg(ctx)
            val gone = agg.shares.remove(name)
            if (gone != null) {
                saveAgg(ctx, agg)
                forgetLive(ctx, gone, agg.shares.values)
            }
        }.isSuccess
        return ok && had
    }

    /**
     * Drop the live rows only [gone] stood behind.
     *
     * A live row is one surah on one day, kept in case the engine's record was
     * never written. While records cover it, it is not counted; with the last of
     * them deleted it would be, and the session would be back in the totals.
     */
    private fun forgetLive(ctx: Context, gone: SessionShare, left: Collection<SessionShare>) {
        val surahs = gone.surahs.keys + gone.surah
        val still = left.filter { it.dayKey == gone.dayKey }.flatMap { it.surahs.keys + it.surah }.toSet()
        val rows = load(ctx)
        val keep = rows.filterNot {
            dayKeyOf(it.millis) == gone.dayKey && it.surah in surahs && it.surah !in still
        }
        if (keep.size < rows.size) {
            writeJson(liveFile(ctx), JSONArray().also { arr -> keep.forEach { arr.put(it.toJson()) } })
        }
    }

    /**
     * The record file, unparsed. Null when it is gone.
     *
     * [record] folds the record down to what every report needs; the observer
     * needs the walk itself - the frame ring's timestamps, the emission arrival
     * times (emMs) - which the fold deliberately drops. Same path logic as
     * [recordByName], so the two can never disagree about which file a name
     * points at.
     */
    fun rawRecord(ctx: Context, name: String): String? = try {
        val f = File(File(ctx.filesDir, SESSIONS), name)
        if (f.isFile) f.readText() else null
    } catch (e: Exception) { null }

    /**
     * Everything the practice surface shows, from the durable aggregate plus the
     * live rows.
     *
     * Off the main thread. Callers hold the result in state; nothing in the UI
     * ever touches these files, because a synchronous read of even a few
     * hundred kilobytes during composition is a dropped frame.
     */
    fun summarise(ctx: Context, data: QuranData? = null): Summary {
        ingest(ctx)
        val a = loadAgg(ctx)
        val old = a.earlier
        // Practice only: a session in which nothing was judged stays in the list
        // below, where its report can say why, and counts for nothing else.
        val shares = a.shares.values.filter { it.counts }
        val days = (PracticeShares.days(shares) + old.days).distinct().sorted()

        val perSurah = HashMap<Int, IntArray>()
        for (part in listOf(PracticeShares.bySurah(shares), old.surahs)) {
            for ((n, v) in part) {
                val acc = perSurah.getOrPut(n) { IntArray(5) }
                for (i in 0 until 5) acc[i] += v.getOrElse(i) { 0 }
            }
        }

        // Live rows the engine's own records never saw - a session that ended
        // before its record was flushed still counts.
        //
        // The test is "was this surah practised on this day at all". The previous
        // version asked whether the day was missing OR the surah was missing,
        // which quietly DROPPED any live row whose day and surah both appeared in
        // the aggregate - and since records and live rows overlap by construction,
        // some rows counted toward the per-surah list while being excluded from
        // the headline totals beside it. Two numbers, one screen, no agreement.
        val live = load(ctx)
        val seenDays = days.toHashSet()
        val liveOnly = live.filter { l ->
            val dk = dayKeyOf(l.millis)
            !perSurah.containsKey(l.surah) || !seenDays.contains(dk)
        }
        val liveCorrect = liveOnly.sumOf { it.correct }
        val liveWrong = liveOnly.sumOf { it.wrong }
        val liveSkipped = liveOnly.sumOf { it.skipped }
        val totalCorrect = old.correct + shares.sumOf { it.correct } + liveCorrect
        val totalWrong = old.wrong + shares.sumOf { it.wrong } + liveWrong
        val totalSkipped = old.skipped + shares.sumOf { it.skipped } + liveSkipped
        val totalJudged = (totalCorrect + totalWrong).toInt()

        // Per-surah mastery is assembled from BOTH stores. Folding only the
        // engine records left the list empty, because those records carry no
        // verdicts at all - the live rows are the only place the numbers exist,
        // so ignoring them meant "By surah" always read zero while the accuracy
        // tile above it showed a real figure. Two numbers from one screen, one
        // of them a lie by omission.
        // Real surah lengths, so "how much of this surah did you cover" has a
        // denominator. Without it the mastery term divided by a constant and the
        // bar was really just accuracy wearing a costume.
        val ayahCounts = HashMap<Int, Int>()
        if (data != null) {
            runCatching {
                for (n in 1..114) data.surahInfo(n)?.let { ayahCounts[n] = it.ayahCount }
            }
        }

        val bySurah = HashMap<Int, SurahProgress>()
        perSurah.entries.filter { it.key > 0 }.forEach { (s, v) ->
            bySurah[s] = SurahProgress(
                surah = s, sessions = v[4],
                reached = PracticeShares.reached(shares, s),
                ayahCount = ayahCounts[s] ?: 0,
                correct = v[0], wrong = v[1], skipped = v[2], unknown = v[3],
                lastPractised = shares.filter { s in it.surahs }.maxOfOrNull { it.startedAt } ?: 0L,
            )
        }
        // The same rows the headline totals use, not `live`. Feeding per-surah from
        // a different row set than the tiles above it is how two numbers on one
        // screen end up disagreeing.
        liveOnly.forEach { l ->
            if (l.surah <= 0) return@forEach
            val p = bySurah[l.surah]
            bySurah[l.surah] = if (p == null) {
                SurahProgress(
                    surah = l.surah, sessions = 1, reached = l.ayahs,
                    ayahCount = ayahCounts[l.surah] ?: 0,
                    correct = l.correct, wrong = l.wrong, skipped = l.skipped, unknown = l.unknown,
                    lastPractised = l.millis,
                )
            } else {
                p.copy(
                    sessions = p.sessions + 1,
                    reached = maxOf(p.reached, l.ayahs),
                    correct = p.correct + l.correct,
                    wrong = p.wrong + l.wrong,
                    skipped = p.skipped + l.skipped,
                    unknown = p.unknown + l.unknown,
                    lastPractised = maxOf(p.lastPractised, l.millis),
                )
            }
        }
        val surahs = bySurah.values.sortedByDescending { it.judged }

        val hardest = PracticeShares.toWorkOn(shares).take(40)
            .map { HardWord(it.key, it.times, it.lastAt, it.cleanSince) }

        // Newest first, by when it began. The name carries that too, but not as a
        // number that sorts: "s-9..." comes after "s-10...".
        val recent = a.shares.entries.sortedByDescending { it.value.startedAt }
            .asSequence().mapNotNull { recordByName(ctx, it.key) }.take(20).toList()

        val allDays = (days + liveOnly.map { dayKeyOf(it.millis) }).distinct().sorted()

        val totalUnknown = old.unknown + shares.sumOf { it.unknown } + liveOnly.sumOf { it.unknown }
        val withUnknown = totalCorrect + totalWrong + totalSkipped + totalUnknown

        // Oldest first, and built from the persisted series rather than from
        // `recent`, because `recent` only holds records that still exist on disk.
        val series = a.shares.entries
            .sortedBy { it.value.startedAt }
            .map { (name, v) ->
                SessionPoint(
                    dayKey = v.dayKey,
                    // Null is "nothing was judged", which is not zero percent.
                    accuracy = if (v.judged > 0) v.correct.toFloat() / v.judged else null,
                    wpm = v.wpm.coerceIn(0.0, 200.0),
                    judged = v.judged,
                    wrong = v.wrong,
                    durationSec = v.durationSec,
                    surah = v.surah,
                    ayat = v.ayat,
                    name = name,
                )
            }

        return Summary(
            sessions = old.sessions + shares.size + liveOnly.size,
            judgedWords = totalJudged,
            letters = shares.sumOf { it.letters }.takeIf { it > 0L },
            ayatDone = shares.sumOf { it.ayatDone.toLong() }.takeIf { it > 0L },
            totalTimeSec = shares.sumOf { it.durationSec.toLong() },
            // Distinct ayat, from the per-ayah map. The old value was
            // `Agg.ayahs`, which accumulated `perSurah.size` - a count of
            // surahs per session - and was then displayed under the word "ayat".
            ayahs = (old.ayat + shares.sumOf { it.ayat.toLong() }).toInt() + liveOnly.size,
            // Same correction as Record.accuracy: only words the engine actually
            // judged are in the denominator, so a run of skipped words produces no
            // figure instead of a zero.
            accuracy = if (totalJudged > 0) totalCorrect.toFloat() / totalJudged else null,
            accuracyWithUnknown = if (withUnknown > 0) totalCorrect.toFloat() / withUnknown else null,
            currentStreak = currentStreak(allDays),
            longestStreak = longestRun(allDays),
            surahs = surahs,
            days = allDays,
            recent = recent,
            hardest = hardest,
            recordsIngested = a.shares.size,
            series = series,
        )
    }


    /**
     * The newest [n] sessions, without reading the rest.
     *
     * For the home screen, which shows two rows and one place to resume. Asking
     * [summarise] for them parsed twenty records - twice, and on the main thread,
     * each time the screen came up.
     */
    fun latest(ctx: Context, n: Int): List<Record> = try {
        File(ctx.filesDir, SESSIONS)
            .listFiles { _, name -> name.endsWith(".json") }.orEmpty()
            .sortedByDescending { it.name.split("-").getOrNull(1)?.toLongOrNull() ?: 0L }
            .asSequence().mapNotNull { recordByName(ctx, it.name) }.take(n).toList()
    } catch (e: Exception) {
        Log.w(TAG, "could not list session records", e); emptyList()
    }

    /** Sessions worth remembering is a judgement; the caller decides by opening one. */
    fun record(ctx: Context, name: String): Record? = recordByName(ctx, name)

    /**
     * "surah:ayah" -> consecutive clean sessions, from the durable shares.
     * See [PracticeShares.cleanPasses] for what counts and what never does.
     *
     * Ingests first, so the session whose report is open counts itself: the
     * line under an ayah is the streak AFTER this recitation, not before it.
     * Like [summarise], a read for the UI belongs off the main thread.
     */
    fun cleanPasses(ctx: Context): Map<String, Int> {
        ingest(ctx)
        return PracticeShares.cleanPasses(loadAgg(ctx).shares.values)
    }

    // ---- day keys --------------------------------------------------------

    /**
     * Local-calendar day as `YYYYMMDD`, so days sort as numbers and a streak is
     * arithmetic rather than a timezone-sensitive instant comparison.
     *
     * `java.time` is not available: `minSdk` is 24 and the build has no core
     * library desugaring.
     */
    fun dayKeyOf(millis: Long): Long {
        if (millis <= 0L) return 0L
        val c = Calendar.getInstance()
        c.timeInMillis = millis
        return c.get(Calendar.YEAR).toLong() * 10_000 +
            (c.get(Calendar.MONTH) + 1).toLong() * 100 +
            c.get(Calendar.DAY_OF_MONTH).toLong()
    }

    fun shiftDay(key: Long, by: Int): Long {
        val c = Calendar.getInstance()
        c.clear()
        c.set((key / 10_000).toInt(), ((key / 100) % 100 - 1).toInt(), (key % 100).toInt())
        c.add(Calendar.DAY_OF_MONTH, by)
        return dayKeyOf(c.timeInMillis)
    }

    /**
     * Consecutive days ending today, or ending yesterday if today is still empty.
     *
     * Counting from yesterday matters: opening the app in the morning before
     * reciting would otherwise report a broken streak for a day the user has not
     * had a chance to practise on. A streak is meant to be broken by a missed
     * day, not by an early morning.
     */
    private fun currentStreak(days: List<Long>): Int {
        if (days.isEmpty()) return 0
        val today = dayKeyOf(System.currentTimeMillis())
        var cursor = when {
            days.contains(today) -> today
            days.contains(shiftDay(today, -1)) -> shiftDay(today, -1)
            else -> return 0
        }
        var n = 0
        while (days.contains(cursor)) { n++; cursor = shiftDay(cursor, -1) }
        return n
    }

    private fun longestRun(days: List<Long>): Int {
        var best = 0; var run = 0; var prev: Long? = null
        for (d in days) {
            run = if (prev != null && d == shiftDay(prev!!, 1)) run + 1 else 1
            if (run > best) best = run
            prev = d
        }
        return best
    }

    /**
     * Folds the engine's live verdict map into a tally that survives its pruning.
     *
     * ## Why this exists
     *
     * The engine keeps verdicts in a map it prunes to `lock +/- 2` on every
     * frame, and clears outright when the surah changes. So reading that map at
     * the end of a session does not read the session - it reads the last five
     * ayat, which by then are the ones after the recitation stopped.
     *
     * Measured on the device: four recorded sessions produced 89 SKIPPED and 1
     * CORRECT, which reads as "you recited almost nothing correctly" and is
     * almost certainly an artefact. The lock had moved through those ayat; the
     * words had verdicts; the verdicts were gone before anyone looked.
     *
     * So this holds its own copy and updates it on every emission, keeping only
     * words whose verdict actually CHANGED. Reading a delta rather than a
     * snapshot is what makes it correct: a word passes through UNKNOWN, SKIPPED
     * and CORRECT over a recitation, and counting every state it passed through
     * would triple-count it.
     */
    class Tally {
        private val seen = HashMap<String, WordStatus>()

        /**
         * Fold one emission. Returns the DELTA - only words whose verdict moved.
         *
         * Words that vanished from the map are kept, not dropped: their absence
         * is the engine's pruning, not a retraction.
         */
        fun fold(current: Map<String, WordStatus>): Session? {
            var correct = 0; var wrong = 0; var skipped = 0; var unknown = 0
            var touched = 0
            for ((k, v) in current) {
                if (seen[k] == v) continue
                seen[k] = v
                touched++
                when (v) {
                    WordStatus.CORRECT -> correct++
                    WordStatus.WRONG -> wrong++
                    WordStatus.SKIPPED -> skipped++
                    else -> unknown++
                }
            }
            if (touched == 0) return null
            // Same rule as Session.judged: SKIPPED is not a decision.
            val judged = correct + wrong
            if (judged == 0 && unknown == 0) return null
            return Session(
                surah = 0, ayahs = 0,
                correct = correct, wrong = wrong,
                skipped = skipped, unknown = unknown,
                wpm = 0.0, millis = System.currentTimeMillis(),
            )
        }

        /** Fold a whole session's worth and report the running totals. */
        fun foldAll(
            current: Map<String, WordStatus>,
            surah: Int, ayahs: Int, wpm: Double,
        ): Session? {
            fold(current)
            var correct = 0; var wrong = 0; var skipped = 0; var unknown = 0
            for (v in seen.values) {
                when (v) {
                    WordStatus.CORRECT -> correct++
                    WordStatus.WRONG -> wrong++
                    WordStatus.SKIPPED -> skipped++
                    else -> unknown++
                }
            }
            if (seen.isEmpty()) return null
            return Session(surah, ayahs, correct, wrong, skipped, unknown, wpm,
                System.currentTimeMillis())
        }

        fun reset() = seen.clear()
        val size: Int get() = seen.size
    }

    /** A session with nothing judged is not worth recording. */
    fun isWorthRecording(s: Session): Boolean = s.judged >= 1
}
