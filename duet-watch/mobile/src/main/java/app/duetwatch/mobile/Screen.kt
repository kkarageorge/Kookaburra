package app.duetwatch.mobile

import app.duetwatch.shared.Attachment

/**
 * One message as Duet's conversation screen shows it. [cutTop]: the row runs off the top of the
 * screen, so [text] is only the end of the message. [rows]: the list rows that make up [text];
 * Duet draws two rich messages in a row as one bubble, so a line can hold more than one.
 */
data class ScreenLine(
    val text: String, val fromUser: Boolean, val cutTop: Boolean = false, val rows: List<String> = listOf(text),
    val attachments: List<Attachment> = emptyList(),
)

/**
 * The messages Duet's conversation shows, top to bottom. [atEnd]: the list is scrolled to its newest
 * message. [channel]: the name of the channel they are in, null when the screen does not say.
 */
data class Screen(val lines: List<ScreenLine>, val atEnd: Boolean, val channel: String? = null)

/** The part of an accessibility node the parser needs, so the parser can be tested without Android. */
class ScreenNode(
    val text: String?,
    val left: Int,
    val right: Int,
    val editable: Boolean,
    val scrollable: Boolean, // scrolls, or is a list too short to scroll
    val children: List<ScreenNode>,
    val moreBelow: Boolean = false, // a scrolling node says it can still be scrolled down
    val top: Int = 0,
    val bottom: Int = 0,
    val moreAbove: Boolean = false, // and that it can be scrolled up
    val button: Boolean = false,
    val description: String? = null,
)
