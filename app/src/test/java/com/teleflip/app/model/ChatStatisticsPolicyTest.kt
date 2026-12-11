package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatStatisticsPolicyTest {
    private fun reason(
        status: GroupInfoEditPolicy.SelfStatus =
            GroupInfoEditPolicy.SelfStatus.CREATOR,
        supergroup: Boolean = true,
    ): String? =
        ChatStatisticsPolicy.refusalReason(
            selfStatus = status,
            isSupergroup = supergroup,
        )

    @Test
    fun creatorAndAdministratorMaySeeStatistics() {
        assertNull(reason())
        assertNull(
            reason(status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR),
        )
    }

    @Test
    fun membersAndBasicGroupsAreRefused() {
        assertNotNull(reason(status = GroupInfoEditPolicy.SelfStatus.MEMBER))
        assertNotNull(reason(status = GroupInfoEditPolicy.SelfStatus.OTHER))
        assertTrue(reason(supergroup = false)!!.contains("supergroups"))
    }

    @Test
    fun valueLineShowsCountPreviousAndGrowth() {
        val line =
            ChatStatisticsPolicy.valueLine(
                "Members",
                ChatStatisticsPolicy.Value(1234.0, 1100.0, 12.18),
            )
        assertEquals("Members: 1,234 (was 1,100, +12.2%)", line)
        assertEquals(
            "Members: 5",
            ChatStatisticsPolicy.valueLine(
                "Members",
                ChatStatisticsPolicy.Value(5.0),
            ),
        )
        val shrinking =
            ChatStatisticsPolicy.meanLine(
                "Views per post",
                ChatStatisticsPolicy.Value(700.04, 812.5, -13.8),
            )
        assertEquals("Views per post: 700.0 (was 812.5, -13.8%)", shrinking)
    }

    @Test
    fun supergroupLinesCoverCountsAndTopLists() {
        val lines =
            ChatStatisticsPolicy.supergroupLines(
                ChatStatisticsPolicy.SupergroupStats(
                    periodStart = 1764806400,
                    periodEnd = 1765411200,
                    memberCount = ChatStatisticsPolicy.Value(50.0, 40.0, 25.0),
                    topSenders =
                        listOf(
                            ChatStatisticsPolicy.TopInfo(
                                name = "Den Fox",
                                count = 12,
                                detail = "avg 30 chars",
                            ),
                        ),
                    topAdministrators =
                        listOf(
                            ChatStatisticsPolicy.TopInfo(
                                detail = "2 deleted, 1 banned, 0 restricted",
                            ),
                        ),
                    topInviters =
                        listOf(
                            ChatStatisticsPolicy.TopInfo(
                                name = "Den Fox",
                                count = 3,
                            ),
                        ),
                ),
            )
        assertTrue(lines[0].startsWith("📅 2025-"))
        assertTrue(lines.any { it.contains("Members: 50") })
        assertTrue(lines.any { it.contains("Den Fox: 12 messages") })
        assertTrue(lines.any { it.contains("Telegram user: 2 deleted") })
        assertTrue(lines.any { it.contains("added 3 members") })
    }

    @Test
    fun channelLinesCoverMeansAndInteractions() {
        val lines =
            ChatStatisticsPolicy.channelLines(
                ChatStatisticsPolicy.ChannelStats(
                    memberCount = ChatStatisticsPolicy.Value(900.0),
                    meanMessageViewCount =
                        ChatStatisticsPolicy.Value(812.5, 700.0, 16.07),
                    enabledNotificationsPercentage = 42.25,
                    recentInteractions =
                        listOf(
                            ChatStatisticsPolicy.interactionLine(
                                isStory = false,
                                viewCount = 100,
                                forwardCount = 4,
                                reactionCount = 9,
                            ),
                        ),
                ),
            )
        assertTrue(lines.any { it.contains("Views per post: 812.5") })
        assertTrue(lines.any { it.contains("Notifications on: 42.3%") })
        assertTrue(lines.any { it.contains("Post: 100 views, 4 shares") })
        assertEquals("", ChatStatisticsPolicy.periodLabel(0, 0))
    }
}
