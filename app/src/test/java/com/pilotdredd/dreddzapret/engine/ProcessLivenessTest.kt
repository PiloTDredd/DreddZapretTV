package com.pilotdredd.dreddzapret.engine

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class ProcessLivenessTest {
    private class TestProcess(var code: Int? = null) : Process() {
        override fun exitValue(): Int = code ?: throw IllegalThreadStateException("still running")
        override fun waitFor(): Int = exitValue()
        override fun destroy() { code = 0 }
        override fun getInputStream() = ByteArrayInputStream(byteArrayOf())
        override fun getErrorStream() = ByteArrayInputStream(byteArrayOf())
        override fun getOutputStream() = ByteArrayOutputStream()
        // A pre-26-compatible check must never invoke this API-26 method.
        override fun isAlive(): Boolean = throw AssertionError("API 26 method invoked")
    }

    @Test fun runningProcessDoesNotRequireApi26() {
        assertTrue(TestProcess().isAliveCompat())
    }

    @Test fun bothNormalAndErrorExitAreNotRunning() {
        assertFalse(TestProcess(0).isAliveCompat())
        assertFalse(TestProcess(1).isAliveCompat())
    }

    @Test fun terminatedProcessStopsBeingReportedAsRunning() {
        val process = TestProcess()
        assertTrue(process.isAliveCompat())
        process.destroy()
        assertFalse(process.isAliveCompat())
    }
}
