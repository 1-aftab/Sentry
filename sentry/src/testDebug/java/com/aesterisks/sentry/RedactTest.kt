package com.aesterisks.sentry

import com.aesterisks.sentry.check.Entry
import com.aesterisks.sentry.check.Field
import com.aesterisks.sentry.check.Redact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RedactTest {
    @Test fun `only the shape of private text leaves the phone`() {
        assertEquals("Xxxxx Xxxxxx: xxx 99 😀", Redact.shape("Rahul Sharma: hey 42 😀"))
        val report = Entry("Discord", "com.discord", 0, true, true, listOf(Field("title", "Rahul", true), Field("actions", "1"))).report()
        assertFalse(report.contains("Rahul"))
        assertTrue(report.contains("title: Xxxxx") && report.contains("actions: 1"))
    }
}
