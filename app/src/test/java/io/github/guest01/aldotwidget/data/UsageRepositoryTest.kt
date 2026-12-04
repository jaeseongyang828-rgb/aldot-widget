package io.github.guest01.aldotwidget.data

import io.github.guest01.aldotwidget.data.api.AldotApi
import io.github.guest01.aldotwidget.data.api.AldotException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 가짜 서버로 "회선 정보 → 실시간 사용량" 조회 순서와 실패 갈래를 확인한다. */
class UsageRepositoryTest {

    private lateinit var server: MockWebServer
    private lateinit var repository: UsageRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        repository = UsageRepository(AldotApi(OkHttpClient(), server.url("/")))
    }

    @After
    fun tearDown() = server.shutdown()

    private fun json(code: Int, body: String) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private val realTime = """{"resultCode":"0000","firstDay":"2026.11.01","lastDay":"2026.11.03","remainDay":27,
        "useDataList":[{"alloValue":"15728640","useValue":"9744384"}],
        "useVoicList":[{"alloValue":"18000","useValue":"5245"}],
        "useSmsList":[{"alloValue":"100","useValue":"12"}]}"""

    @Test
    fun `아이디가 있는 첫 회선으로 실시간 사용량을 조회한다`() = runBlocking {
        server.enqueue(json(200, """{"resultCode":"0000","entrSvcList":[
            {"entrId":"","xuserId":"X0"},
            {"entrId":"E1","xuserId":"X1","encnTlno":"010-12**-34**","mvnopPtnNm":"알뜰폰","ppNm":"5G 데이터 15GB+"},
            {"entrId":"E2","xuserId":"X2"}]}"""))
        server.enqueue(json(200, realTime))

        val fetch = repository.fetchUsage()

        assertEquals("/umah/fo/care/main/v1/lineInfo", server.takeRequest().requestUrl!!.encodedPath)
        val usageRequest = server.takeRequest().requestUrl!!
        assertEquals("E1", usageRequest.queryParameter("entrId"))
        assertEquals("X1", usageRequest.queryParameter("xUserId"))
        assertEquals("5G 데이터 15GB+", fetch.snapshot.planName)
        assertEquals("알뜰폰", fetch.snapshot.partnerName)
        assertEquals(27, fetch.snapshot.remainDays)
        assertEquals(Quota(18000, 5245), fetch.snapshot.voice)
        // 식별값이 없거나 빈 회선은 고를 수 있는 목록에서 빠진다
        assertEquals(listOf("E1", "E2"), fetch.lines.map { it.entrId })
        assertEquals("E1", fetch.entrId)
    }

    private val twoLines = """{"resultCode":"0000","entrSvcList":[
        {"entrId":"E1","xuserId":"X1","encnTlno":"010-11**-11**","mvnopPtnNm":"알뜰폰","ppNm":"요금제 A"},
        {"entrId":"E2","xuserId":"X2","encnTlno":"010-22**-22**","mvnopPtnNm":"알뜰폰","ppNm":"요금제 B"}]}"""

    @Test
    fun `고른 회선으로 조회한다`() = runBlocking {
        server.enqueue(json(200, twoLines))
        server.enqueue(json(200, realTime))

        val fetch = repository.fetchUsage("E2")

        server.takeRequest()
        val usageRequest = server.takeRequest().requestUrl!!
        assertEquals("E2", usageRequest.queryParameter("entrId"))
        assertEquals("X2", usageRequest.queryParameter("xUserId"))
        assertEquals("E2", fetch.entrId)
        assertEquals(listOf("E1", "E2"), fetch.lines.map { it.entrId })
    }

    @Test
    fun `고른 회선이 목록에 없으면 첫 회선으로 돌아간다`() = runBlocking {
        server.enqueue(json(200, twoLines))
        server.enqueue(json(200, realTime))

        val fetch = repository.fetchUsage("GONE")

        server.takeRequest()
        assertEquals("E1", server.takeRequest().requestUrl!!.queryParameter("entrId"))
        assertEquals("E1", fetch.entrId)
    }

    @Test
    fun `조회할 회선이 없으면 NoLine`() {
        server.enqueue(json(200, """{"resultCode":"0000","entrSvcList":[]}"""))
        assertThrows(AldotException.NoLine::class.java) { runBlocking { repository.fetchUsage() } }
        server.enqueue(json(200, """{"resultCode":"0000"}"""))
        assertThrows(AldotException.NoLine::class.java) { runBlocking { repository.fetchUsage() } }
    }

    @Test
    fun `서버가 정상이 아닌 결과 코드를 주면 그 코드를 담은 서버 오류`() {
        server.enqueue(json(200, """{"resultCode":"E0001","resultMsg":"점검 중"}"""))
        val error = assertThrows(AldotException.Server::class.java) { runBlocking { repository.fetchUsage() } }
        assertEquals("E0001", error.resultCode)
    }

    @Test
    fun `로그인 확인은 회선 정보가 성공하는지로 본다`() = runBlocking {
        server.enqueue(json(200, """{"resultCode":"0000","entrSvcList":[]}"""))
        assertTrue(repository.isLoggedIn())
        server.enqueue(json(401, """{"resultCode":"N0009","resultMsg":"로그아웃"}"""))
        assertFalse(repository.isLoggedIn())
    }
}
