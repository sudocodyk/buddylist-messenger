package com.sudocodyk.buddylist.domain

/** Saved away message ("label" is what shows in the picker, AIM-style). */
data class AwayMessage(val label: String, val text: String)

enum class ThemeId(val label: String) { CLASSIC("Classic"), LUNA("XP Luna"), SIDEKICK("Sidekick") }

enum class SendMethod(val label: String) { AUTO("Automatic"), APPLE_SCRIPT("AppleScript"), PRIVATE_API("Private API") }

enum class FontFace(val label: String) { ARIAL("Arial"), TIMES("Times New Roman"), COURIER("Courier New") }

/** The local text style for messages *you* type (iMessage carries plain text, so this is display-only). */
data class TextStyleSpec(
    val face: FontFace = FontFace.ARIAL,
    val sizeStep: Int = 2, // 0..4 → 10/12/14/17/20 sp, like AIM's size 1..5 buttons
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val color: Long = 0xFF000000,
    val background: Long = 0xFFFFFFFF,
) {
    val sizeSp: Float get() = SIZES[sizeStep.coerceIn(0, SIZES.lastIndex)]

    companion object {
        val SIZES = floatArrayOf(11f, 13f, 15f, 18f, 22f)
    }
}

data class Settings(
    val sounds: Boolean = true,
    val buddyAlerts: Boolean = true,
    val notifications: Boolean = true,
    val onlineMinutes: Int = 30,
    val awayHours: Int = 6,
    val theme: ThemeId = ThemeId.CLASSIC,
    val timestamps: Boolean = true,
    val sendMethod: SendMethod = SendMethod.AUTO,
)

data class Profile(
    val screenName: String = "",
    val profileText: String = "",
)

data class LocalData(
    val settings: Settings = Settings(),
    val profile: Profile = Profile(),
    val groups: List<String> = DEFAULT_GROUPS,
    val assignments: Map<String, String> = emptyMap(), // chatGuid -> group
    val aliases: Map<String, String> = emptyMap(),     // chatGuid -> custom screen name
    val collapsed: Set<String> = emptySet(),
    val awayMessages: List<AwayMessage> = DEFAULT_AWAY,
    val activeAway: AwayMessage? = null,
    val textStyle: TextStyleSpec = TextStyleSpec(),
) {
    companion object {
        val DEFAULT_GROUPS = listOf("Buddies", "Family", "Co-Workers")
        val DEFAULT_AWAY = listOf(
            AwayMessage("Be right back", "I'm away from my phone right now. Back in a few! :-)"),
            AwayMessage("Sleeping", "zZz... dreaming of dial-up tones. Talk tomorrow, %n! (away since %t)"),
            AwayMessage("At the movies", "At the movies. Phone's on silent :-X"),
            AwayMessage("Working", "Heads down at work. I'll IM you back later."),
        )
    }
}
