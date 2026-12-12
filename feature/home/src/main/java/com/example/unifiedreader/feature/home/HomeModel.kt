package com.example.unifiedreader.feature.home

import androidx.compose.runtime.Immutable

/** Where Home's figures come from right now. */
sealed interface HomeSource {
    /** Fresh from Katana Desk. */
    data object Desk : HomeSource

    /**
     * The last answer Katana Desk gave, kept on the phone, from [savedAtEpochMillis]: the desk can't be reached, or
     * ([checking]) it is being asked again right now.
     */
    data class Cached(val savedAtEpochMillis: Long, val checking: Boolean = false) : HomeSource

    /** Paired, the first answer on its way, nothing kept yet. */
    data object Loading : HomeSource

    /** Paired, nothing kept yet, and Katana Desk didn't answer the last ask. */
    data object Unreachable : HomeSource

    /** Not paired: the phone's own reading. */
    data object Phone : HomeSource

    /** Paired with a desk that has no dashboard yet (an older Katana Desk): the phone's own reading meanwhile. */
    data object OlderDesk : HomeSource
}

/** A book as Home shows it anywhere: enough for its cover, the book sheet and opening it. */
@Immutable
data class HomeBookRef(
    val bookId: String,
    val title: String,
    val author: String = "",
    val format: String = "",
    val fraction: Double = 0.0,
    val page: Int? = null,
    val pages: Int? = null,
    val size: String = "",
    val lastDevice: String = "",
)

fun HomeBook.ref() = HomeBookRef(bookId, title, author, format, fraction, lastDevice = lastDevice)

fun HomeContinue.ref() = HomeBookRef(bookId, title, author, format, fraction, page, pages, size, lastDevice)

enum class HomeWordState(val label: String) { New("New"), Learning("Learning"), Learned("Learned") }

/** A saved word: never the sentence it was met in (text from inside the book), only the word and its meaning. */
@Immutable
data class HomeWord(
    val id: String,
    val word: String,
    val meaning: String?,
    val chapter: String?,
    val state: HomeWordState,
    val itemId: String,
    val locatorJson: String?,
)

/** A book's saved words, in reading order (clockwise from the top in the word web). */
@Immutable
data class HomeWordBook(val bookId: String, val title: String, val words: List<HomeWord>, val fraction: Double = 0.0)

/** Everything Home draws. [dashboard] null with [paired] false: nothing to show yet but the pair card. */
@Immutable
data class HomeUiModel(
    val dashboard: HomeDashboard?,
    val source: HomeSource,
    val layout: HomeLayout = HomeLayout.Overview,
    val colour: HomeColour = HomeColour.Lime,
    val goalMinutes: Int = 30,
    val wordBooks: List<HomeWordBook> = emptyList(),
    val nowEpochMillis: Long = System.currentTimeMillis(),
    /** This phone's own name as the desk knows it ("samsung SM-A155F"), when known: a book read last there is "this device". */
    val phoneName: String = DEFAULT_PHONE_NAME,
    /** The round badge in the header: the signed-in Grimmory user's initial, else the paired desk's; blank shows the menu mark. */
    val initial: String = "",
    /** This phone's model ("Galaxy A15"), for the devices sheet. */
    val deviceModel: String = "",
    /** This phone's own id with the desk (its pairing), to find it in the desk's list of devices. */
    val phoneId: String = "",
)

/** [HomeUiModel.phoneName] when the desk's name for this phone isn't known. */
const val DEFAULT_PHONE_NAME = "your device"

/** The names this phone goes by: the desk's ("samsung SM-A155F") and its own ("Galaxy A15"). */
internal val HomeUiModel.thisPhoneNames: List<String>
    get() = listOf(phoneName, deviceModel).map(String::trim).filter { it.isNotEmpty() && it != DEFAULT_PHONE_NAME }

/**
 * Whether [device] of the desk's list is this phone: its own pairing, or one under a name this phone goes by (the desk
 * keeps a phone's older pairings too, under the same model name).
 */
internal fun isThisPhone(device: HomeDevice, phoneId: String, names: Collection<String>): Boolean =
    !device.isPc && (phoneId.isNotBlank() && device.id == phoneId || names.any { it.equals(device.name.trim(), ignoreCase = true) })

/** What Home's taps do; every tappable thing on it does one of these. */
interface HomeActions {
    fun openBook(book: HomeBookRef)
    fun downloadBook(book: HomeBookRef)
    fun canDownload(book: HomeBookRef): Boolean
    fun showInLibrary(book: HomeBookRef)
    fun openLibrary()
    fun openLists()
    fun openWords()
    fun openSettings()
    fun openJournal()
    fun openMenu()
    fun pair()
    fun retry()
    fun setLayout(layout: HomeLayout)
    fun setColour(colour: HomeColour)
    fun setGoal(minutes: Int)
    fun openWordInBook(word: HomeWord)
    fun reviewWord(word: HomeWord, known: Boolean)

    /** Notes (the bottom bar's third tab). */
    fun openNotes() = Unit

    /** Home itself, from another tab of the bottom bar. */
    fun openHome() = Unit

    /** The header's sun / moon: light to dark and back. */
    fun toggleTheme() = Unit

    /** The bottom bar: Home, Library, Notes, Words, Journal. */
    fun openTab(tab: KatanaTab) {
        when (tab) {
            KatanaTab.Home -> openHome()
            KatanaTab.Library -> openLibrary()
            KatanaTab.Notes -> openNotes()
            KatanaTab.Words -> openWords()
            KatanaTab.Journal -> openJournal()
        }
    }

    /** Does nothing: previews and screenshots. */
    object None : HomeActions {
        override fun openBook(book: HomeBookRef) = Unit
        override fun downloadBook(book: HomeBookRef) = Unit
        override fun canDownload(book: HomeBookRef) = false
        override fun showInLibrary(book: HomeBookRef) = Unit
        override fun openLibrary() = Unit
        override fun openLists() = Unit
        override fun openWords() = Unit
        override fun openSettings() = Unit
        override fun openJournal() = Unit
        override fun openMenu() = Unit
        override fun pair() = Unit
        override fun retry() = Unit
        override fun setLayout(layout: HomeLayout) = Unit
        override fun setColour(colour: HomeColour) = Unit
        override fun setGoal(minutes: Int) = Unit
        override fun openWordInBook(word: HomeWord) = Unit
        override fun reviewWord(word: HomeWord, known: Boolean) = Unit
    }
}

/** The period the figures cover: the board's Week / 30 days / Year switch. */
enum class HomePeriod(val label: String, val words: String) {
    Week("Week", "this week"),
    Month("30 days", "last 30 days"),
    Year("Year", "this year"),
}
