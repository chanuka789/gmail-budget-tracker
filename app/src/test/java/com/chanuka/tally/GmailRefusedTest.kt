package com.chanuka.tally

import com.chanuka.tally.data.gmail.GmailRefusedException
import com.chanuka.tally.data.gmail.GmailRefusedException.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GmailRefusedTest {
    @Test fun apiTurnedOff() {
        val body = """{"error":{"code":403,"message":"Gmail API has not been used in project 123456789 before or it is disabled. Enable it by visiting https://console.developers.google.com/apis/api/gmail.googleapis.com/overview?project=123456789 then retry.","errors":[{"message":"x","domain":"usageLimits","reason":"accessNotConfigured","extendedHelp":"https://console.developers.google.com"}],"status":"PERMISSION_DENIED","details":[{"@type":"type.googleapis.com/google.rpc.ErrorInfo","reason":"SERVICE_DISABLED","domain":"googleapis.com","metadata":{"service":"gmail.googleapis.com","consumer":"projects/123456789","activationUrl":"https://console.developers.google.com/apis/api/gmail.googleapis.com/overview?project=123456789"}}]}}"""
        val e = GmailRefusedException.from(body)
        assertEquals(Kind.ApiOff, e.kind)
        assertTrue(e.message!!.contains("123456789"))
        assertEquals("https://console.developers.google.com/apis/api/gmail.googleapis.com/overview?project=123456789", e.fixUrl)
    }

    @Test fun permissionNotTicked() {
        val body = """{"error":{"code":403,"message":"Request had insufficient authentication scopes.","errors":[{"reason":"insufficientPermissions"}],"status":"PERMISSION_DENIED","details":[{"reason":"ACCESS_TOKEN_SCOPE_INSUFFICIENT"}]}}"""
        val e = GmailRefusedException.from(body)
        assertEquals(Kind.NoPermission, e.kind)
        assertNull(e.fixUrl)
    }

    @Test fun otherLinksAreNotTrusted() {
        val body = """{"error":{"code":403,"message":"has not been used in project 1","details":[{"reason":"SERVICE_DISABLED","metadata":{"activationUrl":"https://evil.example.com/x"}}]}}"""
        assertNull(GmailRefusedException.from(body).fixUrl)
    }

    @Test fun unknownBodyStillReadable() {
        assertEquals(Kind.Other, GmailRefusedException.from("not json").kind)
    }
}
