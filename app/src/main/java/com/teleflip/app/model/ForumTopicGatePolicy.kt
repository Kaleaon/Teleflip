// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/*
 * Closed-topic send gating + General-topic hide/show (forum
 * slice 5b). A closed topic only accepts messages from admins
 * who can manage topics; everyone else got a raw server error
 * after the compose box had already cleared. This policy holds
 * the plain-words refusal and the General hide/show wording.
 * Unknown rights never block: the server stays the judge, so an
 * admin is never falsely refused. Pure: no Android classes,
 * plain-JUnit testable.
 */
object ForumTopicGatePolicy {
    /**
     * Plain-words reason a send into [topic] must not go out, or
     * null when it may. [canManageTopics] is null when the
     * user's rights in the chat are not known yet — then the
     * send proceeds and Telegram decides, exactly as before.
     */
    fun closedSendRefusal(
        topic: ForumTopicModel?,
        canManageTopics: Boolean?,
    ): String? {
        if (topic == null || !topic.isClosed) return null
        if (canManageTopics != false) return null
        return "Topic “${topic.name}” is closed. Only admins who " +
            "can manage topics can post there. Your message was not sent."
    }

    /** Whether [topic] is the forum's General topic. */
    fun isGeneral(topic: ForumTopicModel): Boolean = topic.isGeneral || topic.topicId == ForumTopicNavPolicy.GENERAL_TOPIC_ID

    /** Topics the D-pad list shows as openable rows. */
    fun visibleTopics(topics: List<ForumTopicModel>): List<ForumTopicModel> = topics.filterNot { it.isHidden }

    /** The General topic row, hidden or not, when loaded. */
    fun generalTopic(topics: List<ForumTopicModel>): ForumTopicModel? = topics.firstOrNull { isGeneral(it) }

    /** D-pad row wording for hiding or showing General. */
    fun generalHideToggleLabel(general: ForumTopicModel): String =
        if (general.isHidden) {
            "👁 Show General topic"
        } else {
            "🙈 Hide General topic"
        }

    /** Toast after the General hide/show request lands. */
    fun generalHiddenToast(nowHidden: Boolean): String =
        if (nowHidden) {
            "General topic hidden"
        } else {
            "General topic shown"
        }
}
