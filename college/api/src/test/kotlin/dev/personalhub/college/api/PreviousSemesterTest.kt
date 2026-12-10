package dev.personalhub.college.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PreviousSemesterTest {
    private fun s(id: String) = Semester(id, id)
    // Portal order as shipped: not strictly chronological (an upcoming Winter sits first).
    private val portal = listOf(s("CH20262705"), s("CH20262701"), s("CH20252605"), s("CH20252601"), s("CH20242505"), s("CH20242501"))

    @Test fun fallFollowsPreviousWinter() = assertEquals("CH20252605", previousSemester(portal, s("CH20262701"))?.id)
    @Test fun winterFollowsSameYearFall() = assertEquals("CH20262701", previousSemester(portal, s("CH20262705"))?.id)
    @Test fun oldestHasNone() = assertNull(previousSemester(portal, s("CH20242501")))
    @Test fun otherIdsUseListOrder() = assertEquals("b", previousSemester(listOf(s("a"), s("b"), s("c")), s("a"))?.id)
}
