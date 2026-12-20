package com.nasdroid.power.logic

import com.nasdroid.api.websocket.jsonrpc.MethodCallError
import com.nasdroid.api.websocket.system.SystemApi
import com.nasdroid.core.strongresult.StrongResult
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PowerUseCasesTest {

    private lateinit var systemApi: SystemApi
    private lateinit var rebootSystem: RebootSystem
    private lateinit var shutdownSystem: ShutdownSystem

    @BeforeTest
    fun setUp() {
        systemApi = mockk()
        rebootSystem = RebootSystem(systemApi)
        shutdownSystem = ShutdownSystem(systemApi)
    }

    @Test
    fun `reboot returns success when systemApi succeeds`() = runTest {
        coEvery { systemApi.reboot(delay = null, reason = "maintenance") } returns 1

        assertEquals(StrongResult.success(Unit), rebootSystem(reason = "maintenance"))
    }

    @Test
    fun `reboot maps unauthorized and generic MethodCallError`() = runTest {
        coEvery { systemApi.reboot(delay = null, reason = any()) } throws MethodCallError(207, "Not authenticated")
        assertEquals<StrongResult<Unit, RebootError>>(
            StrongResult.failure(RebootError.Unauthorized),
            rebootSystem(),
        )

        coEvery { systemApi.reboot(delay = null, reason = any()) } throws MethodCallError(-32000, "Busy")
        assertEquals<StrongResult<Unit, RebootError>>(
            StrongResult.failure(RebootError.GenericNetworkError(-32000, "Busy")),
            rebootSystem(),
        )
    }

    @Test
    fun `shutdown returns success when systemApi succeeds`() = runTest {
        coEvery { systemApi.shutdown(delay = null, reason = "power off") } returns 2

        assertEquals(StrongResult.success(Unit), shutdownSystem(reason = "power off"))
    }

    @Test
    fun `shutdown maps unauthorized and generic MethodCallError`() = runTest {
        coEvery { systemApi.shutdown(delay = null, reason = any()) } throws MethodCallError(207, "Not authenticated")
        assertEquals<StrongResult<Unit, ShutdownError>>(
            StrongResult.failure(ShutdownError.Unauthorized),
            shutdownSystem(),
        )

        coEvery { systemApi.shutdown(delay = null, reason = any()) } throws MethodCallError(-32001, "Failed")
        assertEquals<StrongResult<Unit, ShutdownError>>(
            StrongResult.failure(ShutdownError.GenericNetworkError(-32001, "Failed")),
            shutdownSystem(),
        )
    }
}
