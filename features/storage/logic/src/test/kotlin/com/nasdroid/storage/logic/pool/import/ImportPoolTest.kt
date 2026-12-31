package com.nasdroid.storage.logic.pool.import

import com.nasdroid.api.websocket.core.CoreApi
import com.nasdroid.api.websocket.core.Job
import com.nasdroid.api.websocket.pool.ImportPoolParams
import com.nasdroid.api.websocket.pool.PoolApi
import com.nasdroid.core.strongresult.StrongResult
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ImportPoolTest {

    private lateinit var coreApi: CoreApi
    private lateinit var poolApi: PoolApi
    private lateinit var useCase: ImportPool

    @BeforeTest
    fun setUp() {
        coreApi = mockk()
        poolApi = mockk()
        useCase = ImportPool(coreApi = coreApi, poolApi = poolApi)
    }

    @Test
    fun `invoke polls Waiting then Running until Success`() = runTest {
        coEvery { poolApi.importPool(ImportPoolParams(guid = "guid-1", name = "tank")) } returns 42
        coEvery { coreApi.getJob(42) } returnsMany listOf(
            fakeJob(id = 42, state = Job.State.Waiting),
            fakeJob(id = 42, state = Job.State.Running),
            fakeJob(id = 42, state = Job.State.Success),
        )

        val result = useCase(guid = "guid-1", name = "tank")

        assertEquals(StrongResult.success(Unit), result)
    }

    @Test
    fun `invoke returns PoolNotFound when job error contains ENOENT`() = runTest {
        coEvery { poolApi.importPool(any()) } returns 43
        coEvery { coreApi.getJob(43) } returns fakeJob(
            id = 43,
            state = Job.State.Failed,
            error = "[ENOENT] Pool missing not found.",
        )

        val result = useCase(guid = "missing")

        assertEquals(StrongResult.failure(ImportPoolError.PoolNotFound), result)
    }

    @Test
    fun `invoke returns PoolImportFailed for generic job failure`() = runTest {
        coEvery { poolApi.importPool(any()) } returns 44
        coEvery { coreApi.getJob(44) } returns fakeJob(
            id = 44,
            state = Job.State.Failed,
            error = "I/O error",
        )

        val result = useCase(guid = "broken")

        assertEquals(StrongResult.failure(ImportPoolError.PoolImportFailed), result)
    }

    private fun fakeJob(id: Int, state: Job.State, error: String? = null): Job = Job(
        id = id,
        method = "pool.import_pool",
        progress = Job.Progress(),
        error = error,
        state = state,
        timeStarted = Instant.fromEpochSeconds(1_700_000_000),
    )
}
