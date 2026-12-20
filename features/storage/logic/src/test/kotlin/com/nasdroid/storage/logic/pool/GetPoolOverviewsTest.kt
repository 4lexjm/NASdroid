package com.nasdroid.storage.logic.pool

import com.nasdroid.api.websocket.jsonrpc.MethodCallError
import com.nasdroid.api.websocket.pool.Pool
import com.nasdroid.api.websocket.pool.PoolApi
import com.nasdroid.api.websocket.pool.PoolStatus
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class GetPoolOverviewsTest {

    private lateinit var poolApi: PoolApi
    private lateinit var useCase: GetPoolOverviews

    @BeforeTest
    fun setUp() {
        poolApi = mockk()
        useCase = GetPoolOverviews(poolApi)
    }

    @Test
    fun `invoke maps healthy degraded and offline topology and usage health`() = runTest {
        coEvery { poolApi.getPools() } returns listOf(
            Pool(
                id = 1,
                name = "healthy",
                size = 100_000_000_000L,
                allocated = 20_000_000_000L,
                free = 80_000_000_000L,
                topology = Pool.Topology(data = listOf(Pool.VDev(status = PoolStatus.Online))),
            ),
            Pool(
                id = 2,
                name = "degraded-low",
                size = 100_000_000_000L,
                allocated = 95_000_000_000L,
                free = 5_000_000_000L,
                topology = Pool.Topology(
                    data = listOf(
                        Pool.VDev(status = PoolStatus.Online),
                        Pool.VDev(status = PoolStatus.Degraded),
                    )
                ),
            ),
            Pool(
                id = 3,
                name = "offline-full",
                size = 100_000_000_000L,
                allocated = 100_000_000_000L,
                free = 0L,
                topology = Pool.Topology(data = listOf(Pool.VDev(status = PoolStatus.Faulted))),
            ),
        )

        val result = useCase().getOrThrow()

        assertEquals(3, result.size)
        assertEquals(PoolOverview.TopologyHealth.Healthy, result[0].topologyHealth)
        assertEquals(PoolOverview.UsageHealth.Healthy, result[0].usageHealth)

        assertEquals(PoolOverview.TopologyHealth.Degraded(1), result[1].topologyHealth)
        assertEquals(PoolOverview.UsageHealth.LowFreeSpace, result[1].usageHealth)

        assertEquals(PoolOverview.TopologyHealth.Offline, result[2].topologyHealth)
        assertEquals(PoolOverview.UsageHealth.Full, result[2].usageHealth)
    }

    @Test
    fun `invoke returns failure when poolApi throws MethodCallError`() = runTest {
        coEvery { poolApi.getPools() } throws MethodCallError(-32000, "API failure")

        val result = useCase()

        assertTrue(result.isFailure)
        assertIs<MethodCallError>(result.exceptionOrNull())
    }
}
