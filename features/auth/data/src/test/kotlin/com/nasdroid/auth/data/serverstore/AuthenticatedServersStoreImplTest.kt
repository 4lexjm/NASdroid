package com.nasdroid.auth.data.serverstore

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.cash.turbine.test
import com.nasdroid.auth.data.Server
import com.nasdroid.auth.data.serverstore.sqldelight.AuthDatabase
import kotlinx.coroutines.test.runTest
import javax.crypto.KeyGenerator
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AuthenticatedServersStoreImplTest {

    private lateinit var driver: JdbcSqliteDriver
    private lateinit var database: AuthDatabase
    private lateinit var cipher: AesGcmCredentialCipher
    private lateinit var store: AuthenticatedServersStoreImpl

    @BeforeTest
    fun setUp() {
        driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        AuthDatabase.Schema.create(driver)
        database = AuthDatabase(driver)
        val keyGenerator = KeyGenerator.getInstance("AES").apply { init(256) }
        val secretKey = keyGenerator.generateKey()
        cipher = AesGcmCredentialCipher { secretKey }
        store = AuthenticatedServersStoreImpl(database = database, credentialCipher = cipher)
    }

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    @Test
    fun `api key authentication is stored encrypted and decrypted on read`() = runTest {
        val server = Server(uid = "srv-1", serverAddress = "wss://nas.local/api/current", name = "Main NAS")
        val rawKey = "1-secret-api-key-value"

        store.add(server, Authentication.ApiKey(rawKey))

        val storedRow = database.storedServersQueries.selectAuthentication(server.uid).executeAsOne()
        val rawStoredKey = requireNotNull(storedRow.key)
        assertNotEquals(rawKey, rawStoredKey)
        assertTrue(rawStoredKey.startsWith(AesGcmCredentialCipher.VERSION_PREFIX))

        val loadedAuth = store.getAuthentication(server.uid)
        assertEquals(Authentication.ApiKey(rawKey), loadedAuth)
    }

    @Test
    fun `basic authentication password is stored encrypted and decrypted on read`() = runTest {
        val server = Server(uid = "srv-2", serverAddress = "wss://nas2.local/api/current", name = "Backup NAS")
        val rawPassword = "ultra-secret-password!"

        store.add(server, Authentication.Basic(username = "truenas_admin", password = rawPassword))

        val storedRow = database.storedServersQueries.selectAuthentication(server.uid).executeAsOne()
        val rawStoredPassword = requireNotNull(storedRow.password)
        assertEquals("truenas_admin", storedRow.username)
        assertNotEquals(rawPassword, rawStoredPassword)
        assertTrue(rawStoredPassword.startsWith(AesGcmCredentialCipher.VERSION_PREFIX))

        val loadedAuth = store.getAuthentication(server.uid)
        assertEquals(Authentication.Basic(username = "truenas_admin", password = rawPassword), loadedAuth)
    }

    @Test
    fun `legacy plaintext rows remain readable`() = runTest {
        val serverId = "srv-legacy"
        val legacyKey = "legacy-plaintext-key"
        database.apiKeysQueries.insert(key_id = null, key = legacyKey)
        val keyId = database.apiKeysQueries.lastInsertedRowId().executeAsOne()
        database.storedServersQueries.insert(
            server_id = serverId,
            name = "Legacy NAS",
            url = "ws://old.local/websocket",
            basic_auth_id = null,
            api_key_id = keyId,
        )

        val loadedAuth = store.getAuthentication(serverId)
        assertEquals(Authentication.ApiKey(legacyKey), loadedAuth)
    }

    @Test
    fun `getAllServers emits added and deleted servers`() = runTest {
        val server = Server(uid = "srv-3", serverAddress = "wss://nas3.local/api/current", name = "Lab NAS")
        store.getAllServers().test {
            assertEquals(emptyList(), awaitItem())

            store.add(server, Authentication.ApiKey("key-3"))
            assertEquals(listOf(server), awaitItem())

            store.delete(server)
            assertEquals(emptyList(), awaitItem())
        }
    }
}
